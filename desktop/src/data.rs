use crate::Field;
use anyhow::{ensure, Result};
use chrono::{DateTime, Local, NaiveDate};
use rusqlite::{params, Connection};
use std::{
    fs::File,
    io::{Read, Write},
    path::Path,
};
use uuid::Uuid;

pub const TYPES: [&str; 4] = ["TEXT", "NUMBER", "DATE", "EXPIRY"];
pub const TEMPLATES: [&str; 6] = ["CUSTOM", "LOGIN", "PAYMENT", "ACCOUNT", "PASSPORT", "NOTE"];
pub fn id() -> String {
    Uuid::new_v4().to_string()
}

pub fn value(text: &str, kind: i32) -> Result<String> {
    if text.is_empty() || kind == 0 {
        return Ok(text.to_owned());
    }
    match kind {
        1 => {
            let unsigned = text.strip_prefix(['+', '-']).unwrap_or(text);
            let mut pieces = unsigned.split(['.', ',']);
            let digits = |s: &str| !s.is_empty() && s.bytes().all(|b| b.is_ascii_digit());
            ensure!(
                digits(pieces.next().unwrap())
                    && pieces.next().is_none_or(digits)
                    && pieces.next().is_none()
            );
        }
        2 => {
            let date = NaiveDate::parse_from_str(text, "%Y-%m-%d")
                .or_else(|_| NaiveDate::parse_from_str(text, "%d.%m.%Y"))
                .ok()
                .or_else(|| {
                    DateTime::from_timestamp_millis(text.parse().ok()?)
                        .map(|t| t.with_timezone(&Local).date_naive())
                })
                .ok_or_else(|| anyhow::anyhow!("date"))?;
            ensure!(
                date >= NaiveDate::from_ymd_opt(1, 1, 1).unwrap()
                    && date <= NaiveDate::from_ymd_opt(9999, 12, 31).unwrap()
            );
            return Ok(date.to_string());
        }
        3 => {
            if let Ok(date) = NaiveDate::parse_from_str(text, "%Y-%m-%d")
                .or_else(|_| NaiveDate::parse_from_str(text, "%d.%m.%Y"))
            {
                return Ok(date.format("%m/%y").to_string());
            }
            ensure!(text.len() == 4 || (text.len() == 5 && text.as_bytes()[2] == b'/'));
            let digits = text.replace('/', "");
            ensure!(
                digits.len() == 4
                    && digits.bytes().all(|b| b.is_ascii_digit())
                    && (1..=12).contains(&digits[..2].parse::<u8>()?)
            );
            return Ok(format!("{}/{}", &digits[..2], &digits[2..]));
        }
        _ => anyhow::bail!("type"),
    }
    Ok(text.to_string())
}

pub fn template(index: usize, ru: bool) -> Vec<Field> {
    let labels: &[(&str, &str, i32, bool)] = match index {
        1 => &[
            ("Логин", "Login", 0, false),
            ("Пароль", "Password", 0, true),
            ("Сайт", "Website", 0, false),
        ],
        2 => &[
            ("Номер карты", "Card number", 0, true),
            ("Владелец", "Holder", 0, false),
            ("Срок действия", "Expiry", 3, false),
            ("CVV", "CVV", 1, true),
        ],
        3 => &[
            ("Банк", "Bank", 0, false),
            ("Номер счёта", "Account number", 0, true),
            ("БИК", "Bank code", 0, false),
        ],
        4 => &[
            ("ФИО", "Full name", 0, false),
            ("Серия и номер", "Passport number", 0, true),
            ("Кем выдан", "Issuer", 0, false),
            ("Дата выдачи", "Issue date", 2, false),
        ],
        5 => &[("Заметка", "Note", 0, false)],
        _ => &[("", "", 0, false)],
    };
    labels
        .iter()
        .map(|&(a, b, kind, secret)| Field {
            label: if ru { a } else { b }.into(),
            kind,
            secret,
            ..Default::default()
        })
        .collect()
}

pub struct Item {
    pub id: String,
    pub name: String,
    pub icon: String,
}
pub fn list(
    db: &Connection,
    parent: &Option<String>,
    query: &str,
    folders: bool,
) -> Result<Vec<Item>> {
    let sql = if folders {
        "SELECT id,name,coalesce(icon,'folder') FROM folders WHERE ?2 OR parent_id IS ?1 ORDER BY name COLLATE NOCASE"
    } else {
        "SELECT id,title,coalesce(icon,CASE template WHEN 'LOGIN' THEN 'lock' WHEN 'PAYMENT' THEN 'creditcard' WHEN 'ACCOUNT' THEN 'bank' WHEN 'PASSPORT' THEN 'passport' WHEN 'NOTE' THEN 'note' ELSE 'misc' END) FROM cards WHERE ?2 OR folder_id IS ?1 ORDER BY title COLLATE NOCASE"
    };
    let q = query.to_lowercase();
    let mut hits = std::collections::HashSet::new();
    if !q.is_empty() && !folders {
        let mut stmt = db.prepare("SELECT card_id,label,value FROM card_fields WHERE secret=0")?;
        let mut rows = stmt.query([])?;
        while let Some(row) = rows.next()? {
            if [1, 2].iter().any(|&col| {
                row.get::<_, String>(col)
                    .is_ok_and(|s| s.to_lowercase().contains(&q))
            }) {
                hits.insert(row.get::<_, String>(0)?);
            }
        }
    }
    let mut stmt = db.prepare(sql)?;
    let mut result = vec![];
    for row in stmt.query_map(params![parent, !q.is_empty()], |r| {
        Ok(Item {
            id: r.get(0)?,
            name: r.get(1)?,
            icon: r.get(2)?,
        })
    })? {
        let item = row?;
        if item.name.to_lowercase().contains(&q) || hits.contains(&item.id) {
            result.push(item);
        }
    }
    Ok(result)
}

pub fn fields(db: &Connection, id: &str) -> Result<Vec<Field>> {
    let mut stmt = db.prepare(
        "SELECT label,value,secret,type FROM card_fields WHERE card_id=? ORDER BY position",
    )?;
    let rows = stmt.query_map([id], |r| {
        let kind = r.get::<_, String>(3)?;
        Ok(Field {
            label: r.get::<_, String>(0)?.into(),
            value: r.get::<_, String>(1)?.into(),
            secret: r.get(2)?,
            shown: false,
            multiline: r.get::<_, String>(1)?.contains('\n'),
            kind: TYPES.iter().position(|k| *k == kind).unwrap_or(0) as i32,
        })
    })?;
    Ok(rows.collect::<rusqlite::Result<_>>()?)
}

pub fn save(
    db: &mut Connection,
    card: &str,
    parent: &Option<String>,
    name: &str,
    template: usize,
    icon: Option<&str>,
    fields: &[Field],
) -> Result<()> {
    ensure!(!name.trim().is_empty() && !fields.is_empty());
    let tx = db.transaction()?;
    tx.execute(
        "INSERT INTO cards(id,folder_id,title,template,icon) VALUES (?,?,?,?,?)
        ON CONFLICT(id) DO UPDATE SET title=excluded.title,icon=excluded.icon",
        params![card, parent, name.trim(), TEMPLATES[template], icon],
    )?;
    tx.execute("DELETE FROM card_fields WHERE card_id=?", [card])?;
    for (i, f) in fields.iter().enumerate() {
        ensure!(!f.label.trim().is_empty());
        tx.execute(
            "INSERT INTO card_fields(card_id,position,label,value,secret,type) VALUES(?,?,?,?,?,?)",
            params![
                card,
                i,
                f.label.trim(),
                value(&f.value, f.kind)?,
                f.secret,
                TYPES[f.kind as usize]
            ],
        )?;
    }
    tx.commit()?;
    Ok(())
}

pub fn files(db: &Connection, card: &str) -> Result<Vec<(String, String, bool)>> {
    let mut stmt = db.prepare(
        "SELECT id,name,mime LIKE 'image/%' FROM attachments WHERE card_id=? ORDER BY name",
    )?;
    let rows = stmt.query_map([card], |r| Ok((r.get(0)?, r.get(1)?, r.get(2)?)))?;
    Ok(rows.collect::<rusqlite::Result<_>>()?)
}

pub fn attach(db: &mut Connection, card: &str, path: &Path) -> Result<()> {
    let mut input = File::open(path)?;
    let size = input.metadata()?.len();
    let name = path.file_name().unwrap().to_string_lossy();
    let mime = match path
        .extension()
        .and_then(|s| s.to_str())
        .unwrap_or("")
        .to_ascii_lowercase()
        .as_str()
    {
        "jpg" | "jpeg" => "image/jpeg",
        "png" => "image/png",
        "webp" => "image/webp",
        "pdf" => "application/pdf",
        _ => "application/octet-stream",
    };
    let tx = db.transaction()?;
    let key = id();
    tx.execute(
        "INSERT INTO attachments VALUES(?,?,?,?,?)",
        params![key, card, name.as_ref(), mime, size],
    )?;
    let mut buf = vec![0u8; 262144];
    for i in 0..size.div_ceil(262144) {
        let n = (size - i * 262144).min(262144) as usize;
        input.read_exact(&mut buf[..n])?;
        tx.execute(
            "INSERT INTO attachment_parts VALUES(?,?,?)",
            params![key, i, &buf[..n]],
        )?;
    }
    tx.commit()?;
    Ok(())
}

pub fn export(db: &Connection, file: &str, path: &Path) -> Result<()> {
    let mut output = tempfile::NamedTempFile::new_in(path.parent().unwrap())?;
    let size: u64 = db.query_row("SELECT size FROM attachments WHERE id=?", [file], |r| {
        r.get(0)
    })?;
    let mut total = 0;
    let mut stmt =
        db.prepare("SELECT data FROM attachment_parts WHERE attachment_id=? ORDER BY position")?;
    let mut rows = stmt.query([file])?;
    while let Some(row) = rows.next()? {
        let bytes: Vec<u8> = row.get(0)?;
        output.write_all(&bytes)?;
        total += bytes.len() as u64;
    }
    ensure!(total == size);
    output.persist_noclobber(path)?;
    Ok(())
}

pub fn preview(db: &Connection, id: &str) -> Result<image::RgbaImage> {
    let size: usize = db.query_row("SELECT size FROM attachments WHERE id=?", [id], |r| {
        r.get(0)
    })?;
    ensure!(size <= 24 * 1024 * 1024);
    let mut bytes = zeroize::Zeroizing::new(Vec::with_capacity(size));
    let mut stmt =
        db.prepare("SELECT data FROM attachment_parts WHERE attachment_id=? ORDER BY position")?;
    let mut rows = stmt.query([id])?;
    while let Some(row) = rows.next()? {
        let part = row.get_ref(0)?.as_blob()?;
        ensure!(bytes.len() + part.len() <= size);
        bytes.extend_from_slice(part);
    }
    ensure!(bytes.len() == size);
    let mut reader =
        image::ImageReader::new(std::io::Cursor::new(&bytes[..])).with_guessed_format()?;
    let mut limits = image::Limits::default();
    limits.max_image_width = Some(8192);
    limits.max_image_height = Some(8192);
    limits.max_alloc = Some(128 * 1024 * 1024);
    reader.limits(limits);
    Ok(reader.decode()?.thumbnail(1500, 1000).into_rgba8())
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn typed_values() {
        assert_eq!(value("31.01.2027", 3).unwrap(), "01/27");
        assert_eq!(value("0127", 3).unwrap(), "01/27");
        assert!(value("13/27", 3).is_err());
        assert_eq!(value("0012", 1).unwrap(), "0012");
        assert_eq!(value("27.05.1978", 2).unwrap(), "1978-05-27");
    }
    #[test]
    fn search_and_import() -> Result<()> {
        let mut db = Connection::open_in_memory()?;
        for migration in crate::vault::SQL {
            db.execute_batch(migration)?;
        }
        let text = r#"<export><card title="Карта"><field title="Пароль" hidden="1">secret</field><field title="Дата" type="datetime">31.01.2027</field></card></export>"#;
        crate::import::apply(&mut db, text, true, true)?;
        assert!(crate::import::apply(&mut db, text, true, true).is_err());
        assert!(list(&db, &None, "secret", false)?.is_empty());
        let cards = list(&db, &None, "КАРТА", false)?;
        assert_eq!(cards.len(), 1);
        assert_eq!(fields(&db, &cards[0].id)?[1].value.as_str(), "2027-01-31");
        let folder = crate::import::apply(&mut db, text, false, true)?;
        assert_eq!(list(&db, &folder, "", false)?.len(), 1);
        Ok(())
    }
}
