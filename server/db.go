package main

import (
	"database/sql"
	"fmt"
	"os"
	"path/filepath"

	_ "modernc.org/sqlite"
)

func openDB(dbPath string) (*sql.DB, error) {
	if dbPath != ":memory:" {
		if err := os.MkdirAll(filepath.Dir(dbPath), 0o755); err != nil {
			return nil, fmt.Errorf("create db dir: %w", err)
		}
	}

	db, err := sql.Open("sqlite", dbPath)
	if err != nil {
		return nil, fmt.Errorf("open sqlite: %w", err)
	}
	db.SetMaxOpenConns(1)

	pragmas := []string{
		"PRAGMA foreign_keys = ON;",
		"PRAGMA journal_mode = WAL;",
		"PRAGMA busy_timeout = 5000;",
	}
	for _, p := range pragmas {
		if _, err := db.Exec(p); err != nil {
			_ = db.Close()
			return nil, fmt.Errorf("exec pragma %q: %w", p, err)
		}
	}

	if err := migrate(db); err != nil {
		_ = db.Close()
		return nil, fmt.Errorf("migrate: %w", err)
	}
	return db, nil
}

func migrate(db *sql.DB) error {
	schema := `
	CREATE TABLE IF NOT EXISTS users (
		id TEXT PRIMARY KEY,
		email TEXT NOT NULL UNIQUE,
		password_hash TEXT NOT NULL,
		created_at INTEGER NOT NULL
	);

	CREATE TABLE IF NOT EXISTS categories (
		id TEXT PRIMARY KEY,
		user_id TEXT NOT NULL,
		name TEXT NOT NULL,
		created_at INTEGER NOT NULL,
		FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE,
		UNIQUE(user_id, name)
	);

	CREATE TABLE IF NOT EXISTS words (
		id TEXT PRIMARY KEY,
		user_id TEXT NOT NULL,
		text TEXT NOT NULL,
		normalized_text TEXT NOT NULL,
		familiarity TEXT NOT NULL DEFAULT 'unmarked',
		category_id TEXT,
		explanation_json TEXT,
		created_at INTEGER NOT NULL,
		updated_at INTEGER NOT NULL,
		FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE,
		FOREIGN KEY (category_id) REFERENCES categories(id) ON DELETE SET NULL,
		UNIQUE(user_id, normalized_text)
	);

	CREATE INDEX IF NOT EXISTS idx_words_user_created ON words(user_id, created_at DESC);
	CREATE INDEX IF NOT EXISTS idx_categories_user_name ON categories(user_id, name);

	CREATE TABLE IF NOT EXISTS daily_stats (
		day TEXT PRIMARY KEY,
		pv INTEGER NOT NULL DEFAULT 0,
		errors INTEGER NOT NULL DEFAULT 0,
		ai_calls INTEGER NOT NULL DEFAULT 0,
		ai_errors INTEGER NOT NULL DEFAULT 0,
		ai_tokens INTEGER NOT NULL DEFAULT 0
	);

	CREATE TABLE IF NOT EXISTS access_logs (
		id INTEGER PRIMARY KEY AUTOINCREMENT,
		user_id TEXT,
		method TEXT NOT NULL,
		path TEXT NOT NULL,
		route_group TEXT NOT NULL,
		status_code INTEGER NOT NULL,
		duration_ms INTEGER NOT NULL,
		client_ip TEXT NOT NULL,
		user_agent TEXT NOT NULL DEFAULT '',
		created_at INTEGER NOT NULL
	);

	CREATE INDEX IF NOT EXISTS idx_access_logs_created ON access_logs(created_at DESC);
	CREATE INDEX IF NOT EXISTS idx_access_logs_user ON access_logs(user_id, created_at DESC);

	CREATE TABLE IF NOT EXISTS ai_call_logs (
		id INTEGER PRIMARY KEY AUTOINCREMENT,
		user_id TEXT NOT NULL,
		word_id TEXT NOT NULL DEFAULT '',
		word_text TEXT NOT NULL,
		model TEXT NOT NULL,
		status TEXT NOT NULL,
		prompt_tokens INTEGER NOT NULL DEFAULT 0,
		completion_tokens INTEGER NOT NULL DEFAULT 0,
		total_tokens INTEGER NOT NULL DEFAULT 0,
		duration_ms INTEGER NOT NULL DEFAULT 0,
		error_message TEXT NOT NULL DEFAULT '',
		created_at INTEGER NOT NULL
	);

	CREATE INDEX IF NOT EXISTS idx_ai_call_logs_created ON ai_call_logs(created_at DESC);
	CREATE INDEX IF NOT EXISTS idx_ai_call_logs_user ON ai_call_logs(user_id, created_at DESC);

	CREATE TABLE IF NOT EXISTS passages (
		id TEXT PRIMARY KEY,
		user_id TEXT NOT NULL,
		title TEXT NOT NULL,
		content TEXT NOT NULL,
		source TEXT NOT NULL DEFAULT '',
		note TEXT NOT NULL DEFAULT '',
		analysis_json TEXT,
		created_at INTEGER NOT NULL,
		updated_at INTEGER NOT NULL,
		FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
	);

	CREATE INDEX IF NOT EXISTS idx_passages_user_created ON passages(user_id, created_at DESC);

	CREATE TABLE IF NOT EXISTS vip_codes (
		code TEXT PRIMARY KEY,
		days INTEGER NOT NULL DEFAULT 0,
		used_by TEXT,
		used_at INTEGER NOT NULL DEFAULT 0,
		created_at INTEGER NOT NULL
	);
	`
	if _, err := db.Exec(schema); err != nil {
		return err
	}
	_, _ = db.Exec(`ALTER TABLE users ADD COLUMN is_vip INTEGER NOT NULL DEFAULT 0`)
	_, _ = db.Exec(`ALTER TABLE users ADD COLUMN vip_expires_at INTEGER NOT NULL DEFAULT 0`)
	_, _ = db.Exec(`UPDATE users SET is_vip = 1 WHERE id = (SELECT id FROM users ORDER BY created_at ASC LIMIT 1)`)
	backfillHistoricalAICalls(db)
	return nil
}

func backfillHistoricalAICalls(db *sql.DB) {
	var existing int
	if err := db.QueryRow(`SELECT COUNT(*) FROM ai_call_logs`).Scan(&existing); err != nil || existing > 0 {
		return
	}
	_, _ = db.Exec(`
		INSERT INTO ai_call_logs (user_id, word_id, word_text, model, status, total_tokens, duration_ms, created_at)
		SELECT user_id, id, text, 'historical', 'success', 0, 0, updated_at
		FROM words
		WHERE explanation_json IS NOT NULL AND explanation_json != ''
	`)
	_, _ = db.Exec(`
		INSERT INTO daily_stats (day, pv, errors, ai_calls, ai_errors, ai_tokens)
		SELECT strftime('%Y-%m-%d', (created_at / 1000) + 28800, 'unixepoch') AS d,
		       0, 0, COUNT(*), 0, 0
		FROM ai_call_logs
		GROUP BY d
		ON CONFLICT(day) DO UPDATE SET ai_calls = excluded.ai_calls
	`)
}
