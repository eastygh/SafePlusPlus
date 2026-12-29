// Android VaultKeys v1 and VaultBackup SPPB v1. All integers are big-endian.
use aes_gcm::{
    aead::{Aead, Payload},
    Aes256Gcm, KeyInit, Nonce,
};
use anyhow::{ensure, Result};
use argon2::{Algorithm, Argon2, Params, Version};
use hmac::{Hmac, Mac};
use rand::{rngs::OsRng, RngCore};
use rusqlite::{Connection, OpenFlags, TransactionBehavior};
use sha2::Sha256;
use std::{
    fs::{self, File},
    io::{Read, Write},
    path::{Path, PathBuf},
};
use tempfile::{NamedTempFile, TempDir};
use uuid::Uuid;
use zeroize::Zeroizing;

const META: usize = 97;
const HEADER: usize = 49;
type Key = Zeroizing<[u8; 32]>;
type Auth = Hmac<Sha256>;
pub(crate) const SQL: [&str; 8] = [
    include_str!("../sql/1.sql"),
    include_str!("../sql/2.sql"),
    include_str!("../sql/3.sql"),
    include_str!("../sql/4.sql"),
    include_str!("../sql/5.sql"),
    include_str!("../sql/6.sql"),
    include_str!("../sql/7.sql"),
    include_str!("../sql/8.sql"),
];

fn cipher(password: &str, header: &[u8]) -> Result<Aes256Gcm> {
    ensure!(!password.is_empty());
    let mut kek = Zeroizing::new([0u8; 32]);
    let params = Params::new(65536, 3, 4, Some(32)).map_err(|_| anyhow::anyhow!("KDF"))?;
    Argon2::new(Algorithm::Argon2id, Version::V0x13, params)
        .hash_password_into(password.as_bytes(), &header[21..37], &mut kek[..])
        .map_err(|_| anyhow::anyhow!("KDF"))?;
    Ok(Aes256Gcm::new_from_slice(&kek[..]).unwrap())
}

fn wrap(id: Uuid, password: &str, key: &Key) -> Result<[u8; META]> {
    let mut meta = [0; META];
    meta[..5].copy_from_slice(b"SPPK\x01");
    meta[5..21].copy_from_slice(id.as_bytes());
    OsRng.fill_bytes(&mut meta[21..HEADER]);
    let data = cipher(password, &meta)?
        .encrypt(
            Nonce::from_slice(&meta[37..HEADER]),
            Payload {
                msg: &key[..],
                aad: &meta[..HEADER],
            },
        )
        .map_err(|_| anyhow::anyhow!("wrap"))?;
    meta[HEADER..].copy_from_slice(&data);
    Ok(meta)
}

fn unwrap(id: Uuid, password: &str, meta: &[u8]) -> Result<Key> {
    ensure!(meta.len() == META && &meta[..5] == b"SPPK\x01" && &meta[5..21] == id.as_bytes());
    let bytes = Zeroizing::new(
        cipher(password, meta)?
            .decrypt(
                Nonce::from_slice(&meta[37..HEADER]),
                Payload {
                    msg: &meta[HEADER..],
                    aad: &meta[..HEADER],
                },
            )
            .map_err(|_| anyhow::anyhow!("unlock"))?,
    );
    let mut key = Zeroizing::new([0; 32]);
    key.copy_from_slice(&bytes);
    Ok(key)
}

fn auth(key: &Key) -> Auth {
    let mut derive = <Auth as Mac>::new_from_slice(&key[..]).unwrap();
    derive.update(b"SafePlusPlus backup v1");
    let derived = Zeroizing::new(<[u8; 32]>::from(derive.finalize().into_bytes()));
    <Auth as Mac>::new_from_slice(&derived[..]).unwrap()
}

fn transfer(
    mut input: impl Read,
    mut output: impl Write,
    mut size: u64,
    mac: &mut Auth,
) -> Result<()> {
    let mut buf = [0; 65536];
    while size > 0 {
        let n = size.min(buf.len() as u64) as usize;
        input.read_exact(&mut buf[..n])?;
        mac.update(&buf[..n]);
        output.write_all(&buf[..n])?;
        size -= n as u64;
    }
    Ok(())
}

fn connect(dir: &Path, key: &Key, create: bool) -> Result<Connection> {
    use std::fmt::Write as _;
    let mut flags = OpenFlags::SQLITE_OPEN_READ_WRITE;
    if create {
        flags |= OpenFlags::SQLITE_OPEN_CREATE;
    }
    let mut db = Connection::open_with_flags(dir.join("vault.db"), flags)?;
    let mut raw = Zeroizing::new(String::from("PRAGMA key = \"x'"));
    for b in key.iter() {
        write!(&mut *raw, "{b:02x}")?;
    }
    raw.push_str("'\";");
    db.execute_batch(&raw)?;
    let _: String = db.query_row("PRAGMA cipher_version", [], |r| r.get(0))?;
    db.execute_batch(
        "PRAGMA foreign_keys=ON; PRAGMA trusted_schema=OFF; PRAGMA temp_store=MEMORY;",
    )?;
    let journal: String = db.query_row("PRAGMA journal_mode=DELETE", [], |r| r.get(0))?;
    ensure!(journal == "delete");
    let tx = db.transaction_with_behavior(TransactionBehavior::Immediate)?;
    let v: usize = tx.query_row("PRAGMA user_version", [], |r| r.get(0))?;
    ensure!(v <= SQL.len() && (create || v > 0));
    for migration in &SQL[v..] {
        tx.execute_batch(migration)?;
    }
    let hash: String = tx.query_row(
        "SELECT identity_hash FROM room_master_table WHERE id=42",
        [],
        |r| r.get(0),
    )?;
    ensure!(hash == "8cc8a5a70c2e779555da29fb14391de5");
    if v != SQL.len() || !create {
        let result: String = tx.query_row("PRAGMA integrity_check", [], |r| r.get(0))?;
        ensure!(result == "ok");
        ensure!(!tx.prepare("PRAGMA foreign_key_check")?.exists([])?);
    }
    tx.commit()?;
    Ok(db)
}

pub struct Vault {
    pub db: Connection,
    pub dir: PathBuf,
    id: Uuid,
    key: Key,
}

impl Vault {
    pub fn open(dir: PathBuf, password: &str) -> Result<Self> {
        let id = Uuid::parse_str(dir.file_name().unwrap().to_str().unwrap_or(""))?;
        let key = unwrap(id, password, &fs::read(dir.join("vault.meta"))?)?;
        let db = connect(&dir, &key, false)?;
        Ok(Self { db, dir, id, key })
    }

    pub fn create(root: &Path, name: &str, password: &str, backup: Option<&Path>) -> Result<Self> {
        ensure!(!name.trim().is_empty());
        let stage = TempDir::new_in(root)?;
        let mut key = Zeroizing::new([0; 32]);
        if let Some(path) = backup {
            let mut input = File::open(path)?;
            let mut header = [0; 28 + META + 8];
            input.read_exact(&mut header)?;
            ensure!(&header[..8] == b"SPPB\0\0\0\x01");
            ensure!(header[24..28] == (META as u32).to_be_bytes());
            let size = u64::from_be_bytes(header[28 + META..].try_into()?);
            ensure!(
                size > 0
                    && input
                        .metadata()?
                        .len()
                        .checked_sub((header.len() + 32) as u64)
                        == Some(size)
            );
            key = unwrap(
                Uuid::from_slice(&header[8..24])?,
                password,
                &header[28..28 + META],
            )?;
            let mut mac = auth(&key);
            mac.update(&header);
            transfer(
                &mut input,
                File::create(stage.path().join("vault.db"))?,
                size,
                &mut mac,
            )?;
            let mut tag = [0; 32];
            input.read_exact(&mut tag)?;
            mac.verify_slice(&tag)
                .map_err(|_| anyhow::anyhow!("archive"))?;
        } else {
            OsRng.fill_bytes(&mut key[..]);
        }
        let id = Uuid::new_v4();
        fs::write(stage.path().join("vault.meta"), wrap(id, password, &key)?)?;
        fs::write(stage.path().join("name"), name.trim())?;
        drop(connect(stage.path(), &key, backup.is_none())?);
        let dir = root.join(id.to_string());
        fs::rename(stage.path(), &dir)?;
        let db = connect(&dir, &key, false)?;
        Ok(Self { db, dir, id, key })
    }

    pub fn backup(&mut self, path: &Path) -> Result<()> {
        // DELETE journal + reserved write lock keeps the encrypted file stable during the copy.
        let tx = self
            .db
            .transaction_with_behavior(TransactionBehavior::Immediate)?;
        let mut output = NamedTempFile::new_in(path.parent().unwrap())?;
        let mut header = b"SPPB\0\0\0\x01".to_vec();
        header.extend_from_slice(self.id.as_bytes());
        let meta = fs::read(self.dir.join("vault.meta"))?;
        ensure!(meta.len() == META);
        header.extend_from_slice(&(META as u32).to_be_bytes());
        header.extend_from_slice(&meta);
        let db = File::open(self.dir.join("vault.db"))?;
        let size = db.metadata()?.len();
        header.extend_from_slice(&size.to_be_bytes());
        let mut mac = auth(&self.key);
        mac.update(&header);
        output.write_all(&header)?;
        transfer(db, &mut output, size, &mut mac)?;
        output.write_all(&mac.finalize().into_bytes())?;
        output.as_file().sync_all()?;
        tx.commit()?;
        output.persist_noclobber(path)?;
        Ok(())
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn android_fixture() -> Result<()> {
        // Generated with Android VaultKeys.wrap and VaultBackup.write using synthetic data.
        let b = include_bytes!("../tests/android-v1.bin");
        let key = unwrap(Uuid::from_slice(&b[8..24])?, "Проверка-42", &b[28..125])?;
        assert_eq!(&key[..], &(0u8..32).collect::<Vec<_>>()[..]);
        let mut mac = auth(&key);
        mac.update(&b[..b.len() - 32]);
        assert!(mac.verify_slice(&b[b.len() - 32..]).is_ok());
        Ok(())
    }

    #[test]
    fn encrypted_roundtrip() -> Result<()> {
        let root = TempDir::new()?;
        let mut v = Vault::create(root.path(), "A", "abc", None)?;
        v.db.execute("INSERT INTO settings VALUES('test','synthetic marker')", [])?;
        let file = root.path().join("test.sppb");
        v.backup(&file)?;
        let bytes = fs::read(&file)?;
        assert!(!bytes.windows(16).any(|s| s == b"synthetic marker"));
        let restored = Vault::create(root.path(), "B", "abc", Some(&file))?;
        assert_ne!(v.id, restored.id);
        let marker: String =
            restored
                .db
                .query_row("SELECT value FROM settings WHERE name='test'", [], |r| {
                    r.get(0)
                })?;
        assert_eq!(marker, "synthetic marker");
        assert!(Vault::open(v.dir.clone(), "bad").is_err());
        let mut broken = bytes;
        broken[160] ^= 1;
        fs::write(&file, broken)?;
        assert!(Vault::create(root.path(), "C", "abc", Some(&file)).is_err());
        Ok(())
    }
}
