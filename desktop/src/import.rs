use crate::data::{id, value, TYPES};
use anyhow::{ensure, Result};
use roxmltree::{Document, Node};
use rusqlite::{params, Connection};
use std::io::Read;
use std::path::Path;
use zeroize::Zeroizing;

pub fn read(path: &Path) -> Result<Zeroizing<String>> {
    let mut raw = Zeroizing::new(Vec::new());
    std::fs::File::open(path)?
        .take(8388609)
        .read_to_end(&mut raw)?;
    ensure!(raw.len() <= 8388608);
    let text = if raw.starts_with(&[255, 254]) || raw.starts_with(&[254, 255]) {
        ensure!(raw.len() % 2 == 0);
        let units = Zeroizing::new(
            raw[2..]
                .as_chunks::<2>()
                .0
                .iter()
                .map(|p| {
                    if raw[0] == 255 {
                        u16::from_le_bytes([p[0], p[1]])
                    } else {
                        u16::from_be_bytes([p[0], p[1]])
                    }
                })
                .collect::<Vec<_>>(),
        );
        String::from_utf16(&units)?
    } else {
        std::str::from_utf8(&raw)?
            .trim_start_matches('\u{feff}')
            .to_owned()
    };
    ensure!(!text.contains("<!DOCTYPE"));
    Ok(Zeroizing::new(text))
}

pub fn preview(text: &str) -> Result<(usize, usize)> {
    let doc = Document::parse(text)?;
    let (mut folders, mut cards) = (0, 0);
    for (i, n) in doc
        .root_element()
        .descendants()
        .filter(Node::is_element)
        .enumerate()
        .skip(1)
    {
        ensure!(i < 50000 && n.ancestors().take(102).count() <= 101);
        match n.tag_name().name() {
            "folder" => folders += 1,
            "card" => cards += 1,
            "description" | "field" => {}
            _ => anyhow::bail!("element"),
        }
    }
    ensure!(cards + folders > 0);
    Ok((folders, cards))
}

fn visit(db: &Connection, node: Node<'_, '_>, parent: Option<&str>, ru: bool) -> Result<()> {
    for n in node.children().filter(Node::is_element) {
        let key = id();
        let name = n.attribute("title").unwrap_or("").trim();
        if n.has_tag_name("description") {
            ensure!(parent.is_some() && node.has_tag_name("folder"));
            db.execute(
                "UPDATE folders SET description=? WHERE id=?",
                params![n.text(), parent],
            )?;
            continue;
        }
        ensure!(!name.is_empty());
        let icon = n
            .attribute("icon")
            .map(|s| s.trim_start_matches("icons_").trim_end_matches(".png"));
        if n.has_tag_name("folder") {
            db.execute(
                "INSERT INTO folders(id,parent_id,name,icon) VALUES(?,?,?,?)",
                params![key, parent, name, icon],
            )?;
            visit(db, n, Some(&key), ru)?;
        } else {
            ensure!(n.has_tag_name("card"));
            db.execute(
                "INSERT INTO cards(id,folder_id,title,template,icon) VALUES(?,?,?,'CUSTOM',?)",
                params![key, parent, name, icon],
            )?;
            let mut count = 0;
            let mut suggested = None;
            let (mut login, mut password) = (false, false);
            for f in n.children().filter(Node::is_element) {
                let desc = f.has_tag_name("description");
                ensure!((desc || f.has_tag_name("field")) && !f.children().any(|c| c.is_element()));
                let label = if desc {
                    if ru {
                        "Описание"
                    } else {
                        "Description"
                    }
                } else {
                    f.attribute("title").unwrap_or("").trim()
                };
                ensure!(!label.is_empty());
                match label.to_lowercase().as_str() {
                    "логин" | "login" | "username" => login = true,
                    "пароль" | "password" => password = true,
                    "номер карты" | "card number" | "cvv" | "cvc" => {
                        suggested = Some("creditcard")
                    }
                    "номер счёта" | "номер счета" | "iban" | "account number" => {
                        suggested = Some("bank")
                    }
                    "номер паспорта" | "passport number" => {
                        suggested = Some("passport")
                    }
                    "ssid" => suggested = Some("wifi"),
                    _ => {}
                }
                let hidden = desc
                    || f.attribute("hidden")
                        .is_some_and(|s| s != "0" && !s.eq_ignore_ascii_case("false"));
                let mut kind = match f
                    .attribute("type")
                    .unwrap_or("")
                    .to_ascii_lowercase()
                    .as_str()
                {
                    "number" | "numeric" | "num" | "decimal" | "integer" | "int" | "long"
                    | "double" | "float" => 1,
                    "date" | "datetime" | "timestamp" | "calendar" | "birthday" => 2,
                    "expiry" => 3,
                    _ => 0,
                };
                let raw = f.text().unwrap_or("");
                let content = value(raw, kind).unwrap_or_else(|_| {
                    kind = 0;
                    raw.to_owned()
                });
                db.execute("INSERT INTO card_fields(card_id,position,label,value,secret,type) VALUES(?,?,?,?,?,?)",
                    params![key,count,label,content,hidden,TYPES[kind as usize]])?;
                count += 1;
            }
            ensure!(count > 0);
            if login && password && suggested.is_none() {
                suggested = Some("lock");
            }
            if icon.is_none() {
                db.execute(
                    "UPDATE cards SET icon=? WHERE id=?",
                    params![suggested, key],
                )?;
            }
        }
    }
    Ok(())
}

pub fn empty(db: &Connection) -> Result<bool> {
    Ok(db.query_row(
        "SELECT NOT EXISTS(SELECT 1 FROM folders) AND NOT EXISTS(SELECT 1 FROM cards)",
        [],
        |r| r.get(0),
    )?)
}

pub fn apply(db: &mut Connection, text: &str, root: bool, ru: bool) -> Result<Option<String>> {
    preview(text)?;
    let doc = Document::parse(text)?;
    let tx = db.transaction()?;
    let parent = if root {
        ensure!(empty(&tx)?);
        None
    } else {
        let key = id();
        let name = format!(
            "{} · {}",
            if ru {
                "Импорт Сейф+"
            } else {
                "SafeBox import"
            },
            chrono::Local::now().format("%F %T")
        );
        tx.execute(
            "INSERT INTO folders(id,name) VALUES (?,?)",
            params![key, name],
        )?;
        Some(key)
    };
    visit(&tx, doc.root_element(), parent.as_deref(), ru)?;
    tx.commit()?;
    Ok(parent)
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn masked_android_export_if_available() -> Result<()> {
        let path = Path::new("../safebox.typed.masked.xml");
        if !path.exists() {
            return Ok(());
        }
        let text = read(path)?;
        let (folders, cards) = preview(&text)?;
        for root in [true, false] {
            let mut db = Connection::open_in_memory()?;
            db.execute_batch("PRAGMA foreign_keys=ON")?;
            for sql in crate::vault::SQL {
                db.execute_batch(sql)?;
            }
            apply(&mut db, &text, root, true)?;
            assert_eq!(
                db.query_row("SELECT count(*) FROM cards", [], |r| r.get::<_, usize>(0))?,
                cards
            );
            assert_eq!(
                db.query_row("SELECT count(*) FROM folders", [], |r| r.get::<_, usize>(0))?,
                folders + usize::from(!root)
            );
            assert!(!db.prepare("PRAGMA foreign_key_check")?.exists([])?);
        }
        Ok(())
    }
}
