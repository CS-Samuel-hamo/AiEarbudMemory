#!/usr/bin/env python3
"""Convert a raw AiEarbudMemory Room database tar backup into JSON evidence.

This is a desktop migration-safety helper. It reads a tar produced by
collect_backup_evidence.ps1, extracts it to a temporary directory, opens the
SQLite database, and writes the same top-level arrays used by the in-app local
JSON backup export. Provider configs and embedding vectors are intentionally not
exported.
"""

from __future__ import annotations

import argparse
import hashlib
import json
import os
import sqlite3
import sys
import tarfile
import tempfile
from datetime import datetime, timezone
from pathlib import Path


EXPORT_FIELDS = {
    "domains": [
        ("id", "id", ""),
        ("name", "name", ""),
        ("description", "description", ""),
        ("learning_goal", "learning_goal", ""),
        ("current_question", "current_question", ""),
        ("keywords", "keywords", ""),
        ("status", "status", "active"),
        ("created_at", "created_at", 0),
        ("updated_at", "updated_at", 0),
        ("last_active_at", "last_active_at", 0),
    ],
    "sessions": [
        ("id", "id", ""),
        ("domain_id", "domain_id", "default-domain"),
        ("title", "title", ""),
        ("source", "source", ""),
        ("started_at", "started_at", 0),
        ("ended_at", "ended_at", None),
        ("summary", "summary", ""),
        ("created_memory_count", "created_memory_count", 0),
    ],
    "session_summaries": [
        ("id", "id", ""),
        ("session_id", "session_id", ""),
        ("domain_id", "domain_id", "default-domain"),
        ("title", "title", ""),
        ("summary", "summary", ""),
        ("key_takeaways", "key_takeaways", ""),
        ("open_questions", "open_questions", ""),
        ("next_questions", "next_questions", ""),
        ("next_actions", "next_actions", ""),
        ("source_turn_ids", "source_turn_ids", ""),
        ("created_at", "created_at", 0),
        ("updated_at", "updated_at", 0),
    ],
    "open_questions": [
        ("id", "id", ""),
        ("domain_id", "domain_id", "default-domain"),
        ("session_id", "session_id", ""),
        ("summary_id", "summary_id", ""),
        ("question", "question", ""),
        ("status", "status", "open"),
        ("source_turn_ids", "source_turn_ids", ""),
        ("created_at", "created_at", 0),
        ("updated_at", "updated_at", 0),
    ],
    "output_artifacts": [
        ("id", "id", ""),
        ("domain_id", "domain_id", "default-domain"),
        ("type", "type", ""),
        ("title", "title", ""),
        ("content", "content", ""),
        ("source_session_ids", "source_session_ids", ""),
        ("source_memory_ids", "source_memory_ids", ""),
        ("status", "status", "draft"),
        ("created_at", "created_at", 0),
        ("updated_at", "updated_at", 0),
    ],
    "turns": [
        ("id", "id", ""),
        ("session_id", "session_id", ""),
        ("role", "role", ""),
        ("content", "content", ""),
        ("provider_kind", "provider_kind", ""),
        ("provider_model", "provider_model", ""),
        ("created_at", "created_at", 0),
    ],
    "memory_cards": [
        ("id", "id", ""),
        ("domain_id", "domain_id", "default-domain"),
        ("type", "type", "note"),
        ("title", "title", ""),
        ("project_tag", "project_tag", ""),
        ("summary", "summary", ""),
        ("topics", "topics", ""),
        ("keywords", "keywords", ""),
        ("entities", "entities", ""),
        ("content", "content", ""),
        ("embedding_status", "embedding_status", "missing"),
        ("source_session_id", "source_session_id", ""),
        ("source_turn_id", "source_turn_id", ""),
        ("source_turn_ids", "source_turn_ids", ""),
        ("confidence", "confidence", 0.0),
        ("user_pinned", "user_pinned", False),
        ("is_archived", "is_archived", False),
        ("created_at", "created_at", 0),
        ("updated_at", "updated_at", 0),
        ("last_used_at", "last_used_at", None),
    ],
    "rag_events": [
        ("id", "id", ""),
        ("session_id", "session_id", ""),
        ("turn_id", "turn_id", ""),
        ("query", "query", ""),
        ("selected_memory_ids", "selected_memory_ids", ""),
        ("strategy", "strategy", ""),
        ("created_at", "created_at", 0),
    ],
    "beta_events": [
        ("id", "id", ""),
        ("name", "name", ""),
        ("domain_id", "domain_id", ""),
        ("session_id", "session_id", ""),
        ("metadata", "metadata", ""),
        ("created_at", "created_at", 0),
    ],
}

BOOLEAN_FIELDS = {
    ("memory_cards", "user_pinned"),
    ("memory_cards", "is_archived"),
}


def repo_root() -> Path:
    return Path(__file__).resolve().parents[2]


def sha256(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as handle:
        for chunk in iter(lambda: handle.read(1024 * 1024), b""):
            digest.update(chunk)
    return digest.hexdigest().upper()


def utc_timestamp() -> str:
    return datetime.now(timezone.utc).strftime("%Y%m%d-%H%M%S")


def safe_extract_tar(tar_path: Path, target_dir: Path) -> list[str]:
    extracted: list[str] = []
    root = target_dir.resolve()
    with tarfile.open(tar_path, "r") as archive:
        for member in archive.getmembers():
            name = member.name.replace("\\", "/")
            parts = [part for part in name.split("/") if part]
            if not parts or name.startswith("/") or ".." in parts:
                raise ValueError(f"Unsafe tar member path: {member.name}")
            destination = (root / Path(*parts)).resolve()
            if os.path.commonpath([str(root), str(destination)]) != str(root):
                raise ValueError(f"Tar member escapes target directory: {member.name}")
            archive.extract(member, root)
            extracted.append(member.name)
    return extracted


def find_database(extract_root: Path) -> Path:
    preferred = extract_root / "databases" / "aiearbudmemory.db"
    if preferred.exists():
        return preferred
    matches = list(extract_root.rglob("aiearbudmemory.db"))
    if matches:
        return matches[0]
    raise FileNotFoundError("aiearbudmemory.db was not found in the raw backup tar.")


def table_columns(conn: sqlite3.Connection, table: str) -> list[str]:
    return [row["name"] for row in conn.execute(f"PRAGMA table_info({quote_ident(table)})")]


def table_exists(conn: sqlite3.Connection, table: str) -> bool:
    row = conn.execute(
        "SELECT name FROM sqlite_master WHERE type='table' AND name=?",
        (table,),
    ).fetchone()
    return row is not None


def quote_ident(identifier: str) -> str:
    return '"' + identifier.replace('"', '""') + '"'


def normalize_value(table: str, output_name: str, value):
    if value is None:
        return None
    if (table, output_name) in BOOLEAN_FIELDS:
        return bool(value)
    if isinstance(value, bytes):
        return value.hex()
    return value


def row_to_export(table: str, row: sqlite3.Row, columns: set[str]) -> dict:
    result = {}
    for output_name, source_name, default in EXPORT_FIELDS[table]:
        if source_name in columns:
            value = row[source_name]
            if value is None and default is not None:
                value = default
        else:
            value = default
        result[output_name] = normalize_value(table, output_name, value)
    return result


def export_table(conn: sqlite3.Connection, table: str) -> tuple[list[dict], list[str]]:
    if not table_exists(conn, table):
        return [], ["missing_table"]
    columns = set(table_columns(conn, table))
    selected = [source for _, source, _ in EXPORT_FIELDS[table] if source in columns]
    missing_columns = [
        source for _, source, _ in EXPORT_FIELDS[table]
        if source not in columns
    ]
    if not selected:
        return [], [f"no_known_columns:{table}"] + [f"missing_column:{col}" for col in missing_columns]
    select_sql = ", ".join(quote_ident(column) for column in selected)
    rows = [
        row_to_export(table, row, columns)
        for row in conn.execute(f"SELECT {select_sql} FROM {quote_ident(table)}")
    ]
    issues = [f"missing_column:{col}" for col in missing_columns]
    return rows, issues


def read_room_version(conn: sqlite3.Connection) -> str:
    if not table_exists(conn, "room_master_table"):
        return ""
    row = conn.execute("SELECT identity_hash FROM room_master_table LIMIT 1").fetchone()
    return row["identity_hash"] if row else ""


def convert_backup(input_tar: Path, output_json: Path, report_path: Path) -> int:
    input_tar = input_tar.resolve()
    if not input_tar.exists():
        raise FileNotFoundError(f"Backup file does not exist: {input_tar}")

    report_lines: list[str] = []
    report_lines.append("AiEarbudMemory raw Room backup JSON conversion")
    report_lines.append(f"generated_at={datetime.now(timezone.utc).isoformat()}")
    report_lines.append(f"input_backup={input_tar}")
    report_lines.append(f"input_backup_bytes={input_tar.stat().st_size}")
    report_lines.append(f"input_backup_sha256={sha256(input_tar)}")
    report_lines.append("exports_provider_configs=False")
    report_lines.append("exports_embedding_vectors=False")

    output_json.parent.mkdir(parents=True, exist_ok=True)
    report_path.parent.mkdir(parents=True, exist_ok=True)

    with tempfile.TemporaryDirectory(ignore_cleanup_errors=True) as temp_dir:
        extract_root = Path(temp_dir)
        members = safe_extract_tar(input_tar, extract_root)
        report_lines.append(f"tar_members={json.dumps(members, ensure_ascii=False)}")
        db_path = find_database(extract_root)
        report_lines.append(f"database_path_in_temp={db_path}")
        conn = sqlite3.connect(db_path)
        conn.row_factory = sqlite3.Row
        try:
            conn.execute("PRAGMA query_only=ON")
            report_lines.append(f"sqlite_user_version={conn.execute('PRAGMA user_version').fetchone()[0]}")
            report_lines.append(f"room_identity_hash={read_room_version(conn)}")
            exported = {}
            conversion_issues = []
            for table in EXPORT_FIELDS:
                rows, issues = export_table(conn, table)
                exported[table] = rows
                report_lines.append(f"{table}_count={len(rows)}")
                for issue in issues:
                    conversion_issues.append(f"{table}:{issue}")
            if conversion_issues:
                report_lines.append("conversion_issues=" + json.dumps(conversion_issues, ensure_ascii=False))
            else:
                report_lines.append("conversion_issues=[]")
        finally:
            conn.close()

    output_json.write_text(
        json.dumps(exported, ensure_ascii=False, indent=2) + "\n",
        encoding="utf-8",
    )
    report_lines.append(f"output_json={output_json.resolve()}")
    report_lines.append(f"output_json_bytes={output_json.stat().st_size}")
    report_lines.append(f"output_json_sha256={sha256(output_json)}")
    report_lines.append("conversion_status=passed")
    report_path.write_text("\n".join(report_lines) + "\n", encoding="utf-8")
    print(f"Converted JSON backup: {output_json.resolve()}")
    print(f"Conversion report: {report_path.resolve()}")
    return 0


def parse_args(argv: list[str]) -> argparse.Namespace:
    parser = argparse.ArgumentParser(
        description="Convert a raw AiEarbudMemory Room database tar backup to JSON evidence.",
    )
    parser.add_argument("--backup-evidence-path", required=True, help="Raw Room database .tar backup path.")
    parser.add_argument("--output-dir", default="", help="Output directory. Defaults to app/build/outputs/backup_evidence_converted/<timestamp>.")
    parser.add_argument("--output-json", default="", help="Output JSON path.")
    parser.add_argument("--report-path", default="", help="Output conversion report path.")
    return parser.parse_args(argv)


def main(argv: list[str]) -> int:
    args = parse_args(argv)
    timestamp = utc_timestamp()
    root = repo_root()
    output_dir = Path(args.output_dir) if args.output_dir else root / "app" / "build" / "outputs" / "backup_evidence_converted" / timestamp
    output_json = Path(args.output_json) if args.output_json else output_dir / f"aiearbudmemory-converted-backup-{timestamp}.json"
    report_path = Path(args.report_path) if args.report_path else output_dir / "raw_db_backup_conversion_report.txt"
    return convert_backup(Path(args.backup_evidence_path), output_json, report_path)


if __name__ == "__main__":
    try:
        raise SystemExit(main(sys.argv[1:]))
    except Exception as exc:
        print(f"ERROR: {exc}", file=sys.stderr)
        raise SystemExit(1)
