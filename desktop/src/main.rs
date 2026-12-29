#![cfg_attr(all(windows, not(debug_assertions)), windows_subsystem = "windows")]
mod data;
mod import;
mod vault;
use anyhow::{ensure, Result};
use data::Item;
use rand::{rngs::OsRng, seq::SliceRandom, Rng};
use rfd::FileDialog;
use rusqlite::params;
use slint::{ComponentHandle, Model, ModelRc, VecModel};
use std::{
    cell::RefCell,
    fs,
    path::PathBuf,
    rc::Rc,
    time::{Duration, Instant},
};
use zeroize::Zeroizing;
slint::include_modules!();
include!(concat!(env!("OUT_DIR"), "/icons.rs"));

fn model<T: 'static + Clone>(v: Vec<T>) -> ModelRc<T> {
    Rc::new(VecModel::from(v)).into()
}
fn tr<'a>(w: &MainWindow, ru: &'a str, en: &'a str) -> &'a str {
    if w.get_ru() {
        ru
    } else {
        en
    }
}
fn icon_index(key: &str) -> i32 {
    ICONS
        .iter()
        .position(|k| *k == key)
        .map_or(-1, |i| i as i32)
}
fn popup(w: &MainWindow, cmd: &str, ru: &str, en: &str) {
    w.set_dialog(cmd.into());
    w.set_prompt(tr(w, ru, en).into());
    w.set_details("".into());
}
fn clear_card(w: &MainWindow) {
    w.set_current(-1);
    w.set_card_title("".into());
    w.set_fields(Default::default());
    w.set_files(Default::default());
    w.set_preview(Default::default());
    w.set_photos(Default::default());
    w.set_multiline(false);
    w.set_editing(false);
    w.set_icon_index(-1);
}
fn entries(w: &MainWindow, rows: &[Item], folder: bool) -> ModelRc<Entry> {
    let icons = w.get_icons();
    model(
        rows.iter()
            .map(|r| Entry {
                title: r.name.as_str().into(),
                folder,
                badge: r.icon != "folder",
                icon: icons
                    .row_data(icon_index(&r.icon) as usize)
                    .unwrap_or_default(),
            })
            .collect(),
    )
}

#[derive(Default)]
struct State {
    root: PathBuf,
    vaults: Vec<(String, PathBuf)>,
    vault: Option<vault::Vault>,
    parent: Option<String>,
    cards: Vec<Item>,
    folders: Vec<Item>,
    files: Vec<(String, String, bool)>,
    previous: String,
    pending: usize,
    xml: Option<Zeroizing<String>>,
    last: Option<Instant>,
    clipboard: Option<arboard::Clipboard>,
    copied: Option<(Instant, Zeroizing<String>)>,
    system: bool,
    old_icon: i32,
}
impl State {
    fn db(&self) -> Result<&rusqlite::Connection> {
        Ok(&self
            .vault
            .as_ref()
            .ok_or_else(|| anyhow::anyhow!("locked"))?
            .db)
    }
    fn prefs(&self, w: &MainWindow) -> Result<()> {
        fs::write(
            self.root.join("preferences"),
            format!(
                "{} {} {} {} {}",
                w.get_ru(),
                w.get_dark(),
                self.system,
                w.get_lock_index(),
                w.get_clip_index()
            ),
        )?;
        Ok(())
    }
    fn discover(&mut self, w: &MainWindow) -> Result<()> {
        self.vaults.clear();
        for entry in fs::read_dir(&self.root)? {
            let path = entry?.path();
            if path.join("vault.db").is_file()
                && uuid::Uuid::parse_str(&path.file_name().unwrap().to_string_lossy()).is_ok()
            {
                let name = fs::read_to_string(path.join("name"))
                    .unwrap_or_else(|_| format!("Vault {}", self.vaults.len() + 1));
                self.vaults.push((name, path));
            }
        }
        self.vaults.sort();
        w.set_vaults(model(
            self.vaults
                .iter()
                .map(|(name, _)| name.as_str().into())
                .collect(),
        ));
        let last = fs::read_to_string(self.root.join("last")).unwrap_or_default();
        w.set_vault_index(
            self.vaults
                .iter()
                .position(|(_, p)| p.ends_with(&last))
                .unwrap_or(0) as i32,
        );
        w.set_mode(
            if self.vaults.is_empty() {
                "create"
            } else {
                "open"
            }
            .into(),
        );
        Ok(())
    }
    fn lock(&mut self, w: &MainWindow) -> Result<()> {
        self.vault = None;
        self.xml = None;
        self.parent = None;
        self.cards.clear();
        self.folders.clear();
        self.files.clear();
        w.set_unlocked(false);
        w.set_details("".into());
        w.set_dialog("".into());
        w.set_location("".into());
        w.set_draft("".into());
        w.set_query("".into());
        w.set_folders(Default::default());
        w.set_cards(Default::default());
        w.set_password("".into());
        w.set_repeat_password("".into());
        w.set_vault_name("".into());
        w.set_status("".into());
        clear_card(w);
        self.discover(w)
    }
    fn login(&mut self, w: &MainWindow) -> Result<()> {
        let pw = Zeroizing::new(w.get_password().to_string());
        let matched = w.get_password() == w.get_repeat_password();
        w.set_password("".into());
        w.set_repeat_password("".into());
        ensure!(!pw.is_empty() && self.vault.is_none());
        let mode = w.get_mode();
        let name = w.get_vault_name().trim().to_owned();
        let (vault, title) = if mode == "open" {
            let (name, path) = self
                .vaults
                .get(w.get_vault_index() as usize)
                .ok_or_else(|| anyhow::anyhow!("vault"))?;
            (vault::Vault::open(path.clone(), &pw)?, name.clone())
        } else {
            ensure!(
                !name.is_empty()
                    && !self
                        .vaults
                        .iter()
                        .any(|(s, _)| s.to_lowercase() == name.to_lowercase())
            );
            let backup = if mode == "restore" {
                let Some(path) = FileDialog::new().add_filter("SPPB", &["sppb"]).pick_file() else {
                    return Ok(());
                };
                Some(path)
            } else {
                ensure!(matched);
                None
            };
            (
                vault::Vault::create(&self.root, &name, &pw, backup.as_deref())?,
                name,
            )
        };
        fs::write(
            self.root.join("last"),
            vault.dir.file_name().unwrap().as_encoded_bytes(),
        )?;
        self.vault = Some(vault);
        w.set_vault_name(title.into());
        if let Err(e) = self.refresh(w) {
            self.lock(w)?;
            return Err(e);
        }
        w.set_unlocked(true);
        Ok(())
    }
    fn refresh(&mut self, w: &MainWindow) -> Result<()> {
        let q = w.get_query();
        self.folders = data::list(self.db()?, &self.parent, &q, true)?;
        self.cards = data::list(self.db()?, &self.parent, &q, false)?;
        let location = if !q.is_empty() {
            tr(w, "Результаты поиска", "Search results").to_string()
        } else if let Some(id) = &self.parent {
            self.db()?
                .query_row("SELECT name FROM folders WHERE id=?", [id], |r| r.get(0))?
        } else {
            w.get_vault_name().to_string()
        };
        w.set_below_root(self.parent.is_some());
        w.set_location(location.into());
        w.set_folders(entries(w, &self.folders, true));
        w.set_cards(entries(w, &self.cards, false));
        clear_card(w);
        self.files.clear();
        Ok(())
    }
    fn card(&self, w: &MainWindow) -> Result<&Item> {
        self.cards
            .get(w.get_current() as usize)
            .ok_or_else(|| anyhow::anyhow!("no card"))
    }
    fn display(&mut self, w: &MainWindow, i: usize) -> Result<()> {
        let card = &self.cards[i];
        let fields = data::fields(self.db()?, &card.id)?;
        self.files = data::files(self.db()?, &card.id)?;
        clear_card(w);
        w.set_current(i as i32);
        w.set_card_title(card.name.as_str().into());
        w.set_icon_index(icon_index(&card.icon));
        w.set_fields(model(fields));
        w.set_photos(model(self.files.iter().map(|f| f.2).collect()));
        w.set_files(model(
            self.files
                .iter()
                .map(|(_, n, _)| n.as_str().into())
                .collect(),
        ));
        w.set_multiline(false);
        w.set_editing(false);
        Ok(())
    }
    fn save(&mut self, w: &MainWindow) -> Result<()> {
        let id = self
            .card(w)
            .map(|c| c.id.clone())
            .unwrap_or_else(|_| data::id());
        let icon = ICONS.get(w.get_icon_index() as usize).copied();
        let fields: Vec<_> = w.get_fields().iter().collect();
        data::save(
            &mut self.vault.as_mut().unwrap().db,
            &id,
            &self.parent,
            &w.get_card_title(),
            w.get_template_index() as usize,
            icon,
            &fields,
        )?;
        self.refresh(w)?;
        if let Some(index) = self.cards.iter().position(|c| c.id == id) {
            self.display(w, index)?;
        }
        Ok(())
    }
    fn confirm(&mut self, w: &MainWindow, root: bool) -> Result<()> {
        let text = w.get_draft().trim().to_string();
        let icon = ICONS.get(w.get_icon_index() as usize).copied();
        let db = self.db()?;
        match w.get_dialog().as_str() {
            "generate" => {
                let mut pool = Vec::new();
                let mut result = Vec::new();
                for (enabled, set) in [
                    (w.get_pw_lower(), "abcdefghijkmnopqrstuvwxyz"),
                    (w.get_pw_upper(), "ABCDEFGHJKLMNPQRSTUVWXYZ"),
                    (w.get_pw_numbers(), "23456789"),
                    (w.get_pw_symbols(), "!@#$%&*-_"),
                ] {
                    if enabled {
                        pool.extend_from_slice(set.as_bytes());
                        result.push(*set.as_bytes().choose(&mut OsRng).unwrap());
                    }
                }
                ensure!(!pool.is_empty());
                while result.len() < [12, 16, 24, 32, 48, 64][w.get_pw_length() as usize] {
                    result.push(pool[OsRng.gen_range(0..pool.len())]);
                }
                result.shuffle(&mut OsRng);
                let mut fields: Vec<_> = w.get_fields().iter().collect();
                let field = &mut fields[self.pending];
                field.value = String::from_utf8(result)?.into();
                field.secret = true;
                field.shown = false;
                w.set_fields(model(fields));
                w.set_dialog("".into());
                return Ok(());
            }
            "new" => {
                let t = w.get_template_index() as usize;
                clear_card(w);
                w.set_fields(model(data::template(t, w.get_ru())));
                w.set_multiline(t == 5);
                w.set_icon_index(icon_index(
                    ["misc", "lock", "creditcard", "bank", "passport", "note"][t],
                ));
                w.set_editing(true);
                w.set_dialog("".into());
                return Ok(());
            }
            "rename" => {
                ensure!(
                    !text.is_empty()
                        && !self
                            .vaults
                            .iter()
                            .any(|(s, p)| s.to_lowercase() == text.to_lowercase()
                                && p != &self.vault.as_ref().unwrap().dir)
                );
                fs::write(self.vault.as_ref().unwrap().dir.join("name"), &text)?;
                w.set_vault_name(text.into());
            }
            "new-folder" => {
                ensure!(!text.is_empty());
                db.execute(
                    "INSERT INTO folders(id,parent_id,name,icon) VALUES(?,?,?,?)",
                    params![data::id(), self.parent, text, icon],
                )?;
            }
            "edit-folder" => {
                ensure!(!text.is_empty());
                db.execute(
                    "UPDATE folders SET name=?,icon=? WHERE id=?",
                    params![text, icon, self.parent],
                )?;
            }
            "delete-folder" => {
                let parent: Option<String> = db.query_row(
                    "SELECT parent_id FROM folders WHERE id=?",
                    [&self.parent],
                    |r| r.get(0),
                )?;
                db.execute("DELETE FROM folders WHERE id=?", [&self.parent])?;
                self.parent = parent;
            }
            "delete" => {
                db.execute("DELETE FROM cards WHERE id=?", [&self.card(w)?.id])?;
            }
            "detach" => {
                db.execute(
                    "DELETE FROM attachments WHERE id=?",
                    [&self.files[self.pending].0],
                )?;
                self.display(w, w.get_current() as usize)?;
                w.set_dialog("".into());
                return Ok(());
            }
            "xml" | "xml-root" => {
                self.parent = import::apply(
                    &mut self.vault.as_mut().unwrap().db,
                    self.xml.as_ref().unwrap(),
                    root,
                    w.get_ru(),
                )?;
                self.xml = None;
            }
            _ => return Ok(()),
        }
        w.set_dialog("".into());
        w.set_query("".into());
        self.refresh(w)
    }
    fn field(&mut self, w: &MainWindow, cmd: &str, index: usize) -> Result<()> {
        let mut fields: Vec<_> = w.get_fields().iter().collect();
        if cmd == "add" {
            fields.push(Field::default());
        } else {
            let i = if cmd == "kind" { index / 4 } else { index };
            ensure!(i < fields.len());
            match cmd {
                "raise" if i > 0 => fields.swap(i, i - 1),
                "lower" if i + 1 < fields.len() => fields.swap(i, i + 1),
                "remove" => {
                    fields.remove(i);
                }
                "eye" => fields[i].shown = !fields[i].shown,
                "secret" => {
                    fields[i].secret = !fields[i].secret;
                    fields[i].shown = false;
                }
                "kind" => {
                    let kind = (index % 4) as i32;
                    if let Ok(v) = data::value(&fields[i].value, kind) {
                        fields[i].value = v.into();
                    }
                    fields[i].kind = kind;
                }
                "copy" => {
                    if self.clipboard.is_none() {
                        self.clipboard = Some(arboard::Clipboard::new()?);
                    }
                    let value = fields[i].value.to_string();
                    self.clipboard.as_mut().unwrap().set_text(value.clone())?;
                    self.copied = Some((Instant::now(), Zeroizing::new(value)));
                    w.set_status(tr(w, "Скопировано", "Copied").into());
                    return Ok(());
                }
                _ => return Ok(()),
            }
        }
        w.set_fields(Default::default());
        w.set_fields(model(fields));
        Ok(())
    }
    fn clear_clip(&mut self) {
        if let (Some((_, value)), Some(clip)) = (self.copied.take(), self.clipboard.as_mut()) {
            if clip.get_text().is_ok_and(|s| s == *value) {
                let _ = clip.clear();
            }
        }
    }
    fn act(&mut self, w: &MainWindow, cmd: &str, i: usize) -> Result<()> {
        self.last = Some(Instant::now());
        w.set_status("".into());
        if w.get_editing()
            && matches!(
                cmd,
                "folder"
                    | "up"
                    | "new"
                    | "card"
                    | "new-folder"
                    | "edit-folder"
                    | "rename"
                    | "xml"
                    | "backup"
                    | "search"
            )
        {
            w.set_status(
                tr(
                    w,
                    "Сначала сохраните или отмените изменения",
                    "Save or cancel your changes first",
                )
                .into(),
            );
            return Ok(());
        }
        match cmd {
            "create" | "restore" | "open" => {
                w.set_mode(cmd.into());
                w.set_password("".into());
                w.set_repeat_password("".into());
            }
            "login" => {
                self.login(w)?;
            }
            "lock" => self.lock(w)?,
            "about" => {
                popup(w, "about", "Safe Plus Plus", "Safe Plus Plus");
                w.set_details(
                    concat!(
                        "Desktop ",
                        env!("CARGO_PKG_VERSION"),
                        "   ·   Rust   ·   SQLCipher"
                    )
                    .into(),
                );
            }
            "generate" => {
                self.pending = i;
                popup(w, "generate", "Генератор паролей", "Password generator");
                w.set_details(
                    tr(
                        w,
                        "Новый пароль заменит значение поля.",
                        "The new password will replace this field.",
                    )
                    .into(),
                );
            }
            "settings" => popup(w, "settings", "Настройки", "Settings"),
            "language" => {
                w.set_ru(!w.get_ru());
                popup(w, "settings", "Настройки", "Settings");
            }
            "theme" => {
                self.system = false;
                w.set_dark(!w.get_dark());
            }
            "system" => {
                self.system = true;
                w.set_dark(system_dark());
            }
            "dismiss" => {
                w.set_preview(Default::default());
                let dialog = w.get_dialog();
                if dialog == "icons" {
                    w.set_dialog(self.previous.as_str().into());
                    w.set_prompt(tr(w, "Папка", "Folder").into());
                } else {
                    if dialog == "settings" {
                        self.prefs(w)?;
                    }
                    if dialog == "edit-folder" || dialog == "new-folder" {
                        w.set_icon_index(self.old_icon);
                    }
                    self.xml = None;
                    w.set_dialog("".into());
                }
            }
            "backup" => {
                if let Some(path) = FileDialog::new()
                    .set_file_name("SafePlusPlus.sppb")
                    .save_file()
                {
                    self.vault.as_mut().unwrap().backup(&path)?;
                    w.set_status(tr(w, "Копия сохранена", "Backup saved").into());
                }
            }
            "rename" => {
                w.set_draft(w.get_vault_name());
                popup(w, "rename", "Переименовать сейф", "Rename vault");
                w.set_details(
                    tr(
                        w,
                        "Название видно до входа",
                        "This name is visible before unlocking",
                    )
                    .into(),
                );
            }
            "folder" => {
                self.parent = Some(self.folders[i].id.clone());
                w.set_query("".into());
                self.refresh(w)?;
            }
            "up" => {
                if w.get_query().is_empty() && self.parent.is_some() {
                    self.parent = self.db()?.query_row(
                        "SELECT parent_id FROM folders WHERE id=?",
                        [&self.parent],
                        |r| r.get(0),
                    )?;
                }
                w.set_query("".into());
                self.refresh(w)?;
            }
            "search" => self.refresh(w)?,
            "edit-folder" | "new-folder" => {
                self.old_icon = w.get_icon_index();
                if cmd == "edit-folder" {
                    if self.parent.is_none() {
                        w.set_status(tr(w, "Сначала откройте папку", "Open a folder first").into());
                        return Ok(());
                    }
                    let (name,icon,desc):(String,String,String)=self.db()?.query_row("SELECT name,coalesce(icon,''),coalesce(description,'') FROM folders WHERE id=?",[&self.parent],|r|Ok((r.get(0)?,r.get(1)?,r.get(2)?)))?;
                    popup(w, cmd, "Изменить папку", "Edit folder");
                    w.set_draft(name.into());
                    w.set_icon_index(icon_index(&icon));
                    w.set_details(desc.into());
                } else {
                    popup(w, cmd, "Новая папка", "New folder");
                    w.set_draft("".into());
                    w.set_icon_index(-1);
                }
            }
            "icon" => {
                self.previous = w.get_dialog().to_string();
                popup(w, "icons", "Выберите иконку", "Choose icon");
            }
            "pick-icon" => {
                w.set_icon_index(i as i32);
                w.set_dialog(self.previous.as_str().into());
                w.set_prompt(tr(w, "Папка", "Folder").into());
            }
            "confirm" => self.confirm(w, i == 1)?,
            "card" => self.display(w, i)?,
            "new" => {
                w.set_template_index(0);
                popup(w, "new", "Шаблон карточки", "Card template");
            }
            "edit" => w.set_editing(true),
            "save" => self.save(w)?,
            "cancel" => {
                if w.get_current() < 0 {
                    clear_card(w);
                } else {
                    self.display(w, w.get_current() as usize)?;
                }
            }
            "delete" | "delete-folder" | "detach" => {
                self.pending = i;
                popup(w, cmd, "Удалить безвозвратно?", "Delete permanently?");
                w.set_details(match cmd {
                    "delete" => w.get_card_title(),
                    "detach" => self.files[i].1.as_str().into(),
                    _ => w.get_draft(),
                });
            }
            "attach" => {
                if let Some(path) = FileDialog::new().pick_file() {
                    let id = self.card(w)?.id.clone();
                    data::attach(&mut self.vault.as_mut().unwrap().db, &id, &path)?;
                    self.display(w, w.get_current() as usize)?;
                }
            }
            "preview" => {
                let (key, name, _) = &self.files[i];
                let photo = data::preview(self.db()?, key)?;
                let pixels = slint::SharedPixelBuffer::<slint::Rgba8Pixel>::clone_from_slice(
                    photo.as_raw(),
                    photo.width(),
                    photo.height(),
                );
                w.set_preview(slint::Image::from_rgba8(pixels));
                popup(w, "photo", name, name);
            }
            "export" => {
                let name = self.files[i].1.replace(['/', '\\', ':'], "_");
                if let Some(path) = FileDialog::new()
                    .set_title(tr(w, "Сохранить без шифрования", "Export unencrypted"))
                    .set_file_name(name)
                    .save_file()
                {
                    data::export(self.db()?, &self.files[i].0, &path)?;
                }
            }
            "xml" => {
                if let Some(path) = FileDialog::new().add_filter("XML", &["xml"]).pick_file() {
                    let xml = import::read(&path)?;
                    let (folders, cards) = import::preview(&xml)?;
                    self.xml = Some(xml);
                    popup(
                        w,
                        if import::empty(self.db()?)? {
                            "xml-root"
                        } else {
                            "xml"
                        },
                        "Импорт Сейф+",
                        "SafeBox import",
                    );
                    w.set_details(if w.get_ru(){format!("Папок: {folders}   Карточек: {cards}\nПовторный импорт создаст дубликаты. Вложения не переносятся.")}else{format!("Folders: {folders}   Cards: {cards}\nRepeated imports create duplicates. Attachments are excluded.")}.into());
                }
            }
            _ => self.field(w, cmd, i)?,
        }
        Ok(())
    }
}
fn system_dark() -> bool {
    matches!(dark_light::detect(), Ok(dark_light::Mode::Dark))
}

fn main() -> Result<()> {
    let root = directories::ProjectDirs::from("ru", "Easty", "SafePlusPlus")
        .ok_or_else(|| anyhow::anyhow!("Data directory unavailable"))?
        .data_local_dir()
        .to_owned();
    fs::create_dir_all(&root)?;
    #[cfg(unix)]
    {
        use std::os::unix::fs::PermissionsExt;
        fs::set_permissions(&root, fs::Permissions::from_mode(0o700))?;
    }
    let w = MainWindow::new()?;
    let prefs = fs::read_to_string(root.join("preferences")).unwrap_or_default();
    let mut prefs = prefs.split_whitespace();
    w.set_ru(prefs.next() != Some("false"));
    let dark = prefs.next() == Some("true");
    let system = prefs.next() != Some("false");
    w.set_dark(if system { system_dark() } else { dark });
    w.set_lock_index(
        prefs
            .next()
            .and_then(|i| i.parse::<i32>().ok())
            .unwrap_or(1)
            .clamp(0, 3),
    );
    w.set_clip_index(
        prefs
            .next()
            .and_then(|i| i.parse::<i32>().ok())
            .unwrap_or(1)
            .clamp(0, 3),
    );
    let state = Rc::new(RefCell::new(State {
        root,
        system,
        ..Default::default()
    }));
    state.borrow_mut().discover(&w)?;
    let weak = w.as_weak();
    let s = state.clone();
    w.on_act(move |cmd, i| {
        let Some(w) = weak.upgrade() else { return };
        let Ok(mut state) = s.try_borrow_mut() else {
            return;
        };
        if state.act(&w, &cmd, i as usize).is_err() {
            let msg = match cmd.as_str() {
                "login" => tr(
                    &w,
                    "Проверьте название, пароль и файл сейфа",
                    "Check the name, password and vault file",
                ),
                "save" => tr(
                    &w,
                    "Проверьте названия и значения полей. Дата ДД.ММ.ГГГГ, срок ММ/ГГ",
                    "Check names and values. Date YYYY-MM-DD, expiry MM/YY",
                ),
                "backup" | "export" => tr(
                    &w,
                    "Выберите новое имя файла и проверьте доступ",
                    "Choose a new file name and check access",
                ),
                "xml" => tr(&w, "Не удалось прочитать XML", "Cannot read XML"),
                _ => tr(
                    &w,
                    "Не удалось выполнить действие. Проверьте данные",
                    "Could not complete the action. Check the data",
                ),
            };
            w.set_status(msg.into());
        }
    });
    let weak = w.as_weak();
    let s = state.clone();
    w.on_changed(move |i, part, text| {
        let Some(w) = weak.upgrade() else { return };
        if !w.get_editing() {
            return;
        }
        let fields = w.get_fields();
        if let Some(mut f) = fields.row_data(i as usize) {
            if part == "label" {
                f.label = text;
            } else {
                f.value = text;
            }
            fields.set_row_data(i as usize, f);
        }
        if let Ok(mut state) = s.try_borrow_mut() {
            state.last = Some(Instant::now());
        }
    });
    let weak = w.as_weak();
    let s = state.clone();
    let timer = slint::Timer::default();
    timer.start(
        slint::TimerMode::Repeated,
        Duration::from_secs(1),
        move || {
            let Some(w) = weak.upgrade() else { return };
            let Ok(mut state) = s.try_borrow_mut() else {
                return;
            };
            if state.copied.as_ref().is_some_and(|(t, _)| {
                t.elapsed().as_secs() >= [15, 30, 60, 120][w.get_clip_index().clamp(0, 3) as usize]
            }) {
                state.clear_clip();
            }
            if w.get_unlocked()
                && state.last.is_some_and(|t| {
                    t.elapsed().as_secs()
                        >= [60, 300, 900, 1800][w.get_lock_index().clamp(0, 3) as usize]
                })
            {
                let _ = state.lock(&w);
            }
        },
    );
    w.run()?;
    state.borrow_mut().clear_clip();
    Ok(())
}

#[cfg(test)]
mod ui_test {
    use super::*;
    use slint::platform::{
        software_renderer::{MinimalSoftwareWindow, RepaintBufferType},
        Platform, PlatformError, WindowAdapter,
    };
    struct Headless(Rc<MinimalSoftwareWindow>);
    impl Platform for Headless {
        fn create_window_adapter(
            &self,
        ) -> std::result::Result<Rc<dyn WindowAdapter>, PlatformError> {
            Ok(self.0.clone())
        }
    }

    fn snapshot(w: &MainWindow, name: &str) -> Result<()> {
        slint::platform::update_timers_and_animations();
        let pixels = w.window().take_snapshot()?;
        assert_eq!((pixels.width(), pixels.height()), (1210, 770));
        if std::env::var_os("SAFEPP_SNAPSHOTS").is_some() {
            let mut out = b"P6\n1210 770\n255\n".to_vec();
            for px in pixels.as_bytes().as_chunks::<4>().0 {
                out.extend_from_slice(&px[..3]);
            }
            fs::write(format!("target/{name}.ppm"), out)?;
        }
        Ok(())
    }

    #[test]
    fn desktop_flow() -> Result<()> {
        let window = MinimalSoftwareWindow::new(RepaintBufferType::NewBuffer);
        slint::platform::set_platform(Box::new(Headless(window.clone()))).unwrap();
        let w = MainWindow::new()?;
        window.set_size(slint::PhysicalSize::new(1210, 770));
        let tmp = tempfile::tempdir()?;
        let mut s = State {
            root: tmp.path().into(),
            ..Default::default()
        };
        s.discover(&w)?;
        assert_eq!(w.get_icons().row_count(), 90);
        snapshot(&w, "login")?;
        s.act(&w, "settings", 0)?;
        snapshot(&w, "settings")?;
        s.act(&w, "dismiss", 0)?;
        w.set_vault_name("Личный".into());
        w.set_password("test".into());
        w.set_repeat_password("test".into());
        s.act(&w, "login", 0)?;
        for name in ["Банки", "Документы", "Работа"] {
            s.act(&w, "new-folder", 0)?;
            w.set_draft(name.into());
            s.act(&w, "confirm", 0)?;
        }
        s.act(&w, "new", 0)?;
        w.set_template_index(2);
        s.act(&w, "confirm", 0)?;
        w.set_card_title("Основная карта".into());
        let fields = w.get_fields();
        for (i, v) in ["0000 0000 0000 1234", "Иван Петров", "01/27", "123"]
            .iter()
            .enumerate()
        {
            let mut field = fields.row_data(i).unwrap();
            field.value = (*v).into();
            fields.set_row_data(i, field);
        }
        s.act(&w, "save", 0)?;
        snapshot(&w, "cards")?;
        w.set_dark(true);
        s.act(&w, "edit", 0)?;
        snapshot(&w, "editor")?;
        s.act(&w, "generate", 0)?;
        s.act(&w, "confirm", 0)?;
        assert_eq!(w.get_fields().row_data(0).unwrap().value.len(), 24);
        s.act(&w, "icon", 0)?;
        snapshot(&w, "gallery")?;
        s.act(&w, "pick-icon", 5)?;
        s.act(&w, "cancel", 0)?;
        s.act(&w, "settings", 0)?;
        snapshot(&w, "vault-settings")?;
        s.act(&w, "dismiss", 0)?;
        let original = tmp.path().join("attachment.bin");
        let bytes = vec![42u8; 524333];
        fs::write(&original, &bytes)?;
        let card = s.cards[0].id.clone();
        data::attach(&mut s.vault.as_mut().unwrap().db, &card, &original)?;
        let files = data::files(s.db()?, &card)?;
        let out = tmp.path().join("restored.bin");
        data::export(s.db()?, &files[0].0, &out)?;
        assert_eq!(bytes, fs::read(out)?);
        s.act(&w, "lock", 0)?;
        assert_eq!(w.get_fields().row_count(), 0);
        assert!(s.vault.is_none());
        Ok(())
    }
}
