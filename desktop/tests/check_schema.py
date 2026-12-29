"""Rebuild every Android schema from its exported Room JSON and upgrade it."""
from pathlib import Path
import json
import sqlite3

base = Path(__file__).resolve().parents[1]
def schema(version):
    path = next((base.parent / 'app/schemas').glob(f'*/{version}.json'))
    return json.loads(path.read_text())['database']

def create(version):
    db = sqlite3.connect(':memory:')
    db.execute('PRAGMA foreign_keys=ON')
    if version:
        for table in schema(version)['entities']:
            for item in [table, *table.get('indices', [])]:
                db.execute(item['createSql'].replace('${TABLE_NAME}',table['tableName']))
        for query in schema(version)['setupQueries']:
            db.execute(query)
        db.execute(f'PRAGMA user_version={version}')
    return db

def signature(db):
    result = {}
    for (name,) in db.execute("SELECT name FROM sqlite_master WHERE type='table'"):
        for pragma in ('table_info','foreign_key_list','index_list'):
            rows = db.execute(f'PRAGMA {pragma}({name})').fetchall()
            result[name,pragma] = [tuple(None if x=='NULL' else x for x in row) for row in rows]
    return result

expected=signature(create(8))
for old in range(9):
    db=create(old)
    if old:
        db.execute("INSERT INTO settings VALUES ('marker','preserved')")
    if old>=3:
        db.execute("INSERT INTO cards(id,title,template) VALUES('a','Тест','LOGIN')")
        db.execute("INSERT INTO card_fields(card_id,position,label,value,secret) VALUES('a',0,'Пароль','00123',1)")
    for version in range(old+1,9):
        db.executescript((base / f'sql/{version}.sql').read_text())
    assert signature(db)==expected, old
    assert db.execute('PRAGMA user_version').fetchone()==(8,)
    assert db.execute('select identity_hash from room_master_table where id=42').fetchone()==(schema(8)['identityHash'],)
    if old:
        assert db.execute("select value from settings where name='marker'").fetchone()==('preserved',)
    if old>=3:
        assert db.execute('select value,secret,type from card_fields').fetchone()==('00123',1,'TEXT')
    assert db.execute('PRAGMA foreign_key_check').fetchall()==[]
    print(f'{old} -> 8 OK')
