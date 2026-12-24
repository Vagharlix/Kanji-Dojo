-- Base de la version 12, la dernière de l'app d'origine avant FSRS-7, avec un peu de progression.
CREATE TABLE IF NOT EXISTS letter_deck (
    id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
    name TEXT NOT NULL,
    position INTEGER NOT NULL DEFAULT 0 -- bigger values are at the top of the list
);

CREATE TABLE IF NOT EXISTS letter_deck_entry (
    character TEXT NOT NULL,
    deck_id INTEGER NOT NULL,
    PRIMARY KEY(character, deck_id),
    FOREIGN KEY(deck_id) REFERENCES letter_deck(id) ON UPDATE NO ACTION ON DELETE CASCADE
);

CREATE TABLE IF NOT EXISTS vocab_deck (
    id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
    title TEXT NOT NULL,
    position INTEGER NOT NULL DEFAULT 0 -- bigger values are at the top of the list
);

CREATE TABLE IF NOT EXISTS vocab_deck_entry (
    id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
    deck_id INTEGER NOT NULL,
    kanji_reading TEXT,
    kana_reading TEXT NOT NULL,
    meaning TEXT,
    word_id INTEGER,
    FOREIGN KEY(deck_id) REFERENCES vocab_deck(id) ON UPDATE NO ACTION ON DELETE CASCADE
);

CREATE TABLE IF NOT EXISTS fsrs_card (
    key TEXT NOT NULL,
    practice_type INTEGER NOT NULL,
    status INTEGER NOT NULL,
    stability REAL NOT NULL,
    difficulty REAL NOT NULL,
    lapses INTEGER NOT NULL,
    repeats INTEGER NOT NULL,
    last_review INTEGER NOT NULL,
    interval INTEGER NOT NULL,
    PRIMARY KEY(key, practice_type)
);

CREATE TABLE IF NOT EXISTS review_history(
    key TEXT NOT NULL,
    practice_type INTEGER NOT NULL,
    timestamp INTEGER NOT NULL,
    duration INTEGER NOT NULL,
    grade INTEGER NOT NULL,
    mistakes INTEGER NOT NULL,
    deck_id INTEGER NOT NULL,
    PRIMARY KEY(key, practice_type, timestamp)
);

CREATE TABLE text_analysis (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    text TEXT NOT NULL,
    timestamp INTEGER NOT NULL,
    translation TEXT NOT NULL,
    annotatedTextJson TEXT NOT NULL
);

INSERT INTO letter_deck VALUES (1, 'Hiragana', 0), (2, 'JLPT N5', 1);
INSERT INTO letter_deck_entry VALUES ('あ', 1), ('い', 1), ('日', 2), ('本', 2);
INSERT INTO vocab_deck VALUES (1, 'Mots', 0);
INSERT INTO vocab_deck_entry VALUES (1, 1, '日本', 'にほん', NULL, 1582710), (2, 1, NULL, 'ありがとう', 'thanks', NULL);

-- Étudiée, oubliée, sans historique, puis un mot
INSERT INTO fsrs_card VALUES
    ('あ', 0, 2, 12.5, 5.1, 0, 3, 1760000000000, 1036800000),
    ('日', 0, 3, 0.8, 7.9, 1, 2, 1760100000000, 600000),
    ('本', 1, 2, 4.0, 5.0, 0, 1, 1760200000000, 345600000),
    ('1', 10, 1, 1.2, 6.0, 0, 1, 1760300000000, 86400000);
INSERT INTO review_history VALUES
    ('あ', 0, 1759000000000, 8000, 3, 0, 1),
    ('あ', 0, 1759300000000, 6000, 3, 1, 1),
    ('あ', 0, 1760000000000, 5000, 4, 0, 1),
    ('日', 0, 1759900000000, 9000, 3, 0, 2),
    ('日', 0, 1760100000000, 12000, 1, 4, 2),
    ('1', 10, 1760300000000, 4000, 2, 0, 1);
INSERT INTO text_analysis VALUES (1, '日本', 1760000000000, 'Japan', '{}');

PRAGMA user_version = 12;
