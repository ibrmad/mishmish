use rusqlite::{Connection, params};

use crate::error::{ChatError, ChatResult};
use crate::models::SearchHit;

/// Maximum number of decrypted message rows retained in the volatile RAM FTS5 index.
pub const MAX_SEARCH_DOCS: i64 = 10_000;

/// Batch upsert payload for incremental FTS5 synchronization.
#[derive(Debug, Clone)]
pub struct IndexUpsert {
    pub room_id: String,
    pub event_id: String,
    pub sender_name: String,
    pub timestamp_ms: i64,
    pub body: String,
}

/// Ordered mutations processed sequentially by the session's blocking RAM FTS5 writer.
#[derive(Debug, Clone)]
pub enum SearchCommand {
    Batch {
        upserts: Vec<IndexUpsert>,
        removals: Vec<String>,
    },
    RemoveRoom(String),
}

/// Volatile in-memory SQLite FTS5 search index for instant search inside E2EE Matrix rooms.
/// Never persists decrypted message plaintext to disk.
#[derive(Debug)]
pub struct LocalSearchIndex {
    conn: Connection,
}

impl LocalSearchIndex {
    pub fn open_in_memory() -> ChatResult<Self> {
        let conn = Connection::open_in_memory().map_err(|e| ChatError::Search(e.to_string()))?;
        Self::init(conn)
    }

    fn init(conn: Connection) -> ChatResult<Self> {
        conn.execute_batch(
            "
            PRAGMA journal_mode = WAL;
            PRAGMA synchronous = NORMAL;
            CREATE TABLE IF NOT EXISTS search_docs (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                room_id TEXT NOT NULL,
                event_id TEXT NOT NULL UNIQUE,
                sender_name TEXT NOT NULL,
                timestamp_ms INTEGER NOT NULL,
                body TEXT NOT NULL
            );
            CREATE INDEX IF NOT EXISTS idx_search_docs_room_id ON search_docs(room_id);
            CREATE INDEX IF NOT EXISTS idx_search_docs_ts_id ON search_docs(timestamp_ms, id);
            CREATE VIRTUAL TABLE IF NOT EXISTS search_fts USING fts5(
                body,
                sender_name,
                content='search_docs',
                content_rowid='id',
                tokenize='unicode61 remove_diacritics 2'
            );
            CREATE TRIGGER IF NOT EXISTS search_docs_ai AFTER INSERT ON search_docs BEGIN
                INSERT INTO search_fts(rowid, body, sender_name)
                VALUES (new.id, new.body, new.sender_name);
            END;
            CREATE TRIGGER IF NOT EXISTS search_docs_ad AFTER DELETE ON search_docs BEGIN
                INSERT INTO search_fts(search_fts, rowid, body, sender_name)
                VALUES ('delete', old.id, old.body, old.sender_name);
            END;
            CREATE TRIGGER IF NOT EXISTS search_docs_au AFTER UPDATE ON search_docs BEGIN
                INSERT INTO search_fts(search_fts, rowid, body, sender_name)
                VALUES ('delete', old.id, old.body, old.sender_name);
                INSERT INTO search_fts(rowid, body, sender_name)
                VALUES (new.id, new.body, new.sender_name);
            END;
            ",
        )
        .map_err(|e| ChatError::Search(e.to_string()))?;

        Ok(Self { conn })
    }

    /// Inserts or updates (on message edit) an indexed event atomically in FTS5.
    pub fn index_message(
        &self,
        room_id: &str,
        event_id: &str,
        sender_name: &str,
        timestamp_ms: i64,
        body: &str,
    ) -> ChatResult<()> {
        self.conn
            .execute(
                "INSERT INTO search_docs (room_id, event_id, sender_name, timestamp_ms, body)
                 VALUES (?1, ?2, ?3, ?4, ?5)
                 ON CONFLICT(event_id) DO UPDATE SET
                     sender_name = excluded.sender_name,
                     timestamp_ms = excluded.timestamp_ms,
                     body = excluded.body
                 WHERE body != excluded.body OR sender_name != excluded.sender_name",
                params![room_id, event_id, sender_name, timestamp_ms, body],
            )
            .map_err(|e| ChatError::Search(e.to_string()))?;
        prune_excess_docs(&self.conn, MAX_SEARCH_DOCS)?;
        Ok(())
    }

    /// Applies incremental upserts and redaction removals inside a single SQLite transaction,
    /// enforcing the RAM document retention cap.
    pub fn apply_batch(&mut self, upserts: &[IndexUpsert], removals: &[String]) -> ChatResult<()> {
        if upserts.is_empty() && removals.is_empty() {
            return Ok(());
        }
        let tx = self
            .conn
            .transaction()
            .map_err(|e| ChatError::Search(e.to_string()))?;
        {
            let mut upsert_stmt = tx
                .prepare_cached(
                    "INSERT INTO search_docs (room_id, event_id, sender_name, timestamp_ms, body)
                     VALUES (?1, ?2, ?3, ?4, ?5)
                     ON CONFLICT(event_id) DO UPDATE SET
                         sender_name = excluded.sender_name,
                         timestamp_ms = excluded.timestamp_ms,
                         body = excluded.body
                     WHERE body != excluded.body OR sender_name != excluded.sender_name",
                )
                .map_err(|e| ChatError::Search(e.to_string()))?;
            for item in upserts {
                upsert_stmt
                    .execute(params![
                        item.room_id,
                        item.event_id,
                        item.sender_name,
                        item.timestamp_ms,
                        item.body
                    ])
                    .map_err(|e| ChatError::Search(e.to_string()))?;
            }

            let mut delete_stmt = tx
                .prepare_cached("DELETE FROM search_docs WHERE event_id = ?1")
                .map_err(|e| ChatError::Search(e.to_string()))?;
            for event_id in removals {
                delete_stmt
                    .execute(params![event_id])
                    .map_err(|e| ChatError::Search(e.to_string()))?;
            }

            if !upserts.is_empty() {
                prune_excess_docs(&tx, MAX_SEARCH_DOCS)?;
            }
        }
        tx.commit().map_err(|e| ChatError::Search(e.to_string()))?;
        Ok(())
    }

    pub fn remove_event(&self, event_id: &str) -> ChatResult<()> {
        self.conn
            .execute("DELETE FROM search_docs WHERE event_id = ?1", params![event_id])
            .map_err(|e| ChatError::Search(e.to_string()))?;
        Ok(())
    }

    /// Removes all indexed messages for a room (e.g., after leaving the room).
    pub fn remove_room(&self, room_id: &str) -> ChatResult<()> {
        self.conn
            .execute("DELETE FROM search_docs WHERE room_id = ?1", params![room_id])
            .map_err(|e| ChatError::Search(e.to_string()))?;
        Ok(())
    }

    pub fn search(
        &self,
        raw_query: &str,
        room_id: Option<&str>,
        limit: u32,
    ) -> ChatResult<Vec<SearchHit>> {
        let fts_query = sanitize_fts_query(raw_query);
        if fts_query.is_empty() {
            return Ok(vec![]);
        }

        let capped_limit = i64::from(limit.clamp(1, 200));

        let mut hits = Vec::new();
        if let Some(rid) = room_id {
            let mut stmt = self
                .conn
                .prepare(
                    "SELECT d.room_id, d.event_id, d.sender_name, d.timestamp_ms,
                            snippet(search_fts, 0, '[', ']', '…', 12)
                     FROM search_fts
                     JOIN search_docs d ON d.id = search_fts.rowid
                     WHERE search_fts MATCH ?1 AND d.room_id = ?2
                     ORDER BY d.timestamp_ms DESC
                     LIMIT ?3",
                )
                .map_err(|e| ChatError::Search(e.to_string()))?;

            let rows = stmt
                .query_map(params![fts_query, rid, capped_limit], map_hit)
                .map_err(|e| ChatError::Search(e.to_string()))?;

            for row in rows {
                hits.push(row.map_err(|e| ChatError::Search(e.to_string()))?);
            }
        } else {
            let mut stmt = self
                .conn
                .prepare(
                    "SELECT d.room_id, d.event_id, d.sender_name, d.timestamp_ms,
                            snippet(search_fts, 0, '[', ']', '…', 12)
                     FROM search_fts
                     JOIN search_docs d ON d.id = search_fts.rowid
                     WHERE search_fts MATCH ?1
                     ORDER BY d.timestamp_ms DESC
                     LIMIT ?2",
                )
                .map_err(|e| ChatError::Search(e.to_string()))?;

            let rows = stmt
                .query_map(params![fts_query, capped_limit], map_hit)
                .map_err(|e| ChatError::Search(e.to_string()))?;

            for row in rows {
                hits.push(row.map_err(|e| ChatError::Search(e.to_string()))?);
            }
        }

        Ok(hits)
    }
}

fn prune_excess_docs(conn: &Connection, max_docs: i64) -> ChatResult<()> {
    let count: i64 = conn
        .query_row("SELECT COUNT(*) FROM search_docs", [], |row| row.get(0))
        .map_err(|e| ChatError::Search(e.to_string()))?;
    let excess = count - max_docs;
    if excess > 0 {
        conn.execute(
            "DELETE FROM search_docs WHERE id IN (
                 SELECT id FROM search_docs ORDER BY timestamp_ms ASC, id ASC LIMIT ?1
             )",
            params![excess],
        )
        .map_err(|e| ChatError::Search(e.to_string()))?;
    }
    Ok(())
}

fn map_hit(row: &rusqlite::Row<'_>) -> rusqlite::Result<SearchHit> {
    Ok(SearchHit {
        room_id: row.get(0)?,
        event_id: row.get(1)?,
        sender_name: row.get(2)?,
        timestamp_ms: row.get(3)?,
        snippet: row.get(4)?,
    })
}

/// Converts arbitrary user input into safe prefix-matching FTS5 tokens (immune to syntax errors/injection).
fn sanitize_fts_query(raw: &str) -> String {
    raw.split_whitespace()
        .filter_map(|token| {
            let cleaned: String = token
                .chars()
                .filter(|c| c.is_alphanumeric() || *c == '_' || *c == '-')
                .collect();
            if cleaned.is_empty() {
                None
            } else {
                Some(format!("\"{cleaned}\"*"))
            }
        })
        .collect::<Vec<_>>()
        .join(" ")
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn indexes_and_searches_with_prefix_and_injection_safety() {
        let idx = LocalSearchIndex::open_in_memory().unwrap();
        idx.index_message("!r1:ex", "$e1", "Alice", 1_000, "Let's test MatrixRTC calling tomorrow")
            .unwrap();
        idx.index_message("!r2:ex", "$e2", "Bob", 2_000, "Animated stickers look great")
            .unwrap();

        let hits = idx.search("MatrixR", None, 10).unwrap();
        assert_eq!(hits.len(), 1);
        assert_eq!(hits[0].event_id, "$e1");

        // Malformed FTS syntax should safely return empty or clean match, never error
        let safe = idx.search("\"OR NEAR(***", None, 10).unwrap();
        assert!(safe.is_empty());
    }

    #[test]
    fn edits_update_index_and_redactions_remove_events() {
        let mut idx = LocalSearchIndex::open_in_memory().unwrap();
        idx.index_message("!r1:ex", "$e1", "Alice", 1_000, "secret password alpha")
            .unwrap();
        assert_eq!(idx.search("alpha", None, 10).unwrap().len(), 1);

        // Edit replaces old body in FTS5
        idx.apply_batch(
            &[IndexUpsert {
                room_id: "!r1:ex".to_string(),
                event_id: "$e1".to_string(),
                sender_name: "Alice".to_string(),
                timestamp_ms: 1_000,
                body: "updated message beta".to_string(),
            }],
            &[],
        )
        .unwrap();
        assert!(idx.search("alpha", None, 10).unwrap().is_empty());
        assert_eq!(idx.search("beta", None, 10).unwrap().len(), 1);

        // Redaction removes event completely from search
        idx.apply_batch(&[], &["$e1".to_string()]).unwrap();
        assert!(idx.search("beta", None, 10).unwrap().is_empty());
    }

    #[test]
    fn remove_room_purges_only_target_room_and_pruning_enforces_cap() {
        let idx = LocalSearchIndex::open_in_memory().unwrap();
        idx.index_message("!left:ex", "$e1", "Alice", 1_000, "secret room alpha")
            .unwrap();
        idx.index_message("!stay:ex", "$e2", "Bob", 2_000, "kept room alpha")
            .unwrap();

        idx.remove_room("!left:ex").unwrap();
        let hits = idx.search("alpha", None, 10).unwrap();
        assert_eq!(hits.len(), 1);
        assert_eq!(hits[0].room_id, "!stay:ex");

        // Verify pruning drops oldest rows first
        for i in 0..5_i64 {
            idx.index_message("!cap:ex", &format!("$c{i}"), "Carl", 10_000 + i, "bounded doc")
                .unwrap();
        }
        prune_excess_docs(&idx.conn, 3).unwrap();
        let remaining: i64 = idx
            .conn
            .query_row("SELECT COUNT(*) FROM search_docs", [], |row| row.get(0))
            .unwrap();
        assert_eq!(remaining, 3);
        // Oldest doc (!stay:ex at ts=2000) should have been evicted first
        assert!(idx.search("kept", None, 10).unwrap().is_empty());
    }
}
