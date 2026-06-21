$ErrorActionPreference = "Stop"

$toolDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$repoRoot = (Resolve-Path (Join-Path $toolDir "..\..")).Path
$workDir = Join-Path ([System.IO.Path]::GetTempPath()) ("aiearbudmemory-raw-backup-test-" + [System.Guid]::NewGuid().ToString("N"))

New-Item -ItemType Directory -Path $workDir | Out-Null

try {
    $databaseDir = Join-Path $workDir "databases"
    New-Item -ItemType Directory -Path $databaseDir | Out-Null
    $dbPath = Join-Path $databaseDir "aiearbudmemory.db"
    $env:AEM_TEST_DB_PATH = $dbPath

    @'
import os
import sqlite3

db_path = os.environ["AEM_TEST_DB_PATH"]
conn = sqlite3.connect(db_path)
try:
    conn.executescript(
        """
        CREATE TABLE room_master_table (id INTEGER PRIMARY KEY, identity_hash TEXT);
        INSERT INTO room_master_table(id, identity_hash) VALUES(42, 'test-room-hash');

        CREATE TABLE domains (
            id TEXT PRIMARY KEY, name TEXT, description TEXT, learning_goal TEXT,
            current_question TEXT, keywords TEXT, status TEXT,
            created_at INTEGER, updated_at INTEGER, last_active_at INTEGER
        );
        INSERT INTO domains VALUES(
            'domain-1', 'AI earbud', 'desc', 'learn deeply', 'what matters',
            'ai,earbud', 'active', 1, 2, 3
        );

        CREATE TABLE sessions (
            id TEXT PRIMARY KEY, domain_id TEXT, title TEXT, source TEXT,
            started_at INTEGER, ended_at INTEGER, summary TEXT, created_memory_count INTEGER
        );
        INSERT INTO sessions VALUES(
            'session-1', 'domain-1', 'Session title', 'voice', 10, 20, 'session summary', 1
        );

        CREATE TABLE session_summaries (
            id TEXT PRIMARY KEY, session_id TEXT, domain_id TEXT, title TEXT, summary TEXT,
            key_takeaways TEXT, open_questions TEXT, next_questions TEXT, next_actions TEXT,
            source_turn_ids TEXT, created_at INTEGER, updated_at INTEGER
        );
        INSERT INTO session_summaries VALUES(
            'summary-1', 'session-1', 'domain-1', 'Summary title', 'Summary body',
            'takeaway', 'open?', 'next?', 'do it', 'turn-1', 30, 40
        );

        CREATE TABLE open_questions (
            id TEXT PRIMARY KEY, domain_id TEXT, session_id TEXT, summary_id TEXT,
            question TEXT, status TEXT, source_turn_ids TEXT, created_at INTEGER, updated_at INTEGER
        );
        INSERT INTO open_questions VALUES(
            'question-1', 'domain-1', 'session-1', 'summary-1', 'Why?', 'open', 'turn-1', 50, 60
        );

        CREATE TABLE output_artifacts (
            id TEXT PRIMARY KEY, domain_id TEXT, type TEXT, title TEXT, content TEXT,
            source_session_ids TEXT, source_memory_ids TEXT, status TEXT, created_at INTEGER, updated_at INTEGER
        );
        INSERT INTO output_artifacts VALUES(
            'artifact-1', 'domain-1', 'study_note', 'Note', '# Note', 'session-1', 'memory-1', 'draft', 70, 80
        );

        CREATE TABLE turns (
            id TEXT PRIMARY KEY, session_id TEXT, role TEXT, content TEXT, audio_uri TEXT,
            provider_kind TEXT, provider_model TEXT, latency_ms INTEGER, created_at INTEGER
        );
        INSERT INTO turns VALUES(
            'turn-1', 'session-1', 'user', 'We build a Bluetooth earbud AI assistant', NULL,
            'stt', 'local', 123, 90
        );

        CREATE TABLE memory_cards (
            id TEXT PRIMARY KEY, domain_id TEXT, type TEXT, title TEXT, summary TEXT, content TEXT,
            keywords TEXT, topics TEXT, entities TEXT, project_tag TEXT, embedding_status TEXT,
            source_session_id TEXT, source_turn_id TEXT, source_turn_ids TEXT, confidence REAL,
            user_pinned INTEGER, is_archived INTEGER, created_at INTEGER, updated_at INTEGER,
            last_used_at INTEGER
        );
        INSERT INTO memory_cards VALUES(
            'memory-1', 'domain-1', 'concept', 'Bluetooth AI assistant', 'short',
            'long content', 'bluetooth,ai', 'earbud', 'GM1910', 'project',
            'missing', 'session-1', 'turn-1', 'turn-1', 0.9, 1, 0, 100, 110, NULL
        );

        CREATE TABLE rag_events (
            id TEXT PRIMARY KEY, session_id TEXT, turn_id TEXT, query TEXT,
            selected_memory_ids TEXT, strategy TEXT, created_at INTEGER
        );
        INSERT INTO rag_events VALUES(
            'rag-1', 'session-1', 'turn-1', '蓝牙耳机', 'memory-1', 'fts', 120
        );

        CREATE TABLE beta_events (
            id TEXT PRIMARY KEY, name TEXT, domain_id TEXT, session_id TEXT, metadata TEXT, created_at INTEGER
        );
        INSERT INTO beta_events VALUES(
            'beta-1', 'test_step_passed', 'domain-1', 'session-1', '{}', 130
        );

        CREATE TABLE provider_configs (
            id TEXT PRIMARY KEY, kind TEXT, display_name TEXT, base_url TEXT, model TEXT,
            api_key_alias TEXT, is_enabled INTEGER, created_at INTEGER, updated_at INTEGER
        );
        INSERT INTO provider_configs VALUES(
            'provider-1', 'llm', 'Secret Provider', 'https://example.invalid', 'model',
            'secret-alias', 1, 1, 2
        );

        CREATE TABLE embeddings (
            id TEXT PRIMARY KEY, owner_type TEXT, owner_id TEXT, provider_config_id TEXT,
            model TEXT, vector BLOB, dimensions INTEGER, created_at INTEGER
        );
        INSERT INTO embeddings VALUES(
            'embedding-1', 'memory', 'memory-1', 'provider-1', 'bge', X'00010203', 2, 140
        );
        """
    )
    conn.commit()
finally:
    conn.close()
'@ | python -
    if ($LASTEXITCODE -ne 0) {
        throw "test database creation failed"
    }

    $backupTar = Join-Path $workDir "raw-backup.tar"
    tar -cf $backupTar -C $workDir "databases"
    if ($LASTEXITCODE -ne 0) {
        throw "tar creation failed"
    }

    $outputDir = Join-Path $workDir "converted"
    $converter = Join-Path $toolDir "convert_raw_db_backup_to_json.ps1"
    & $converter -BackupEvidencePath $backupTar -OutputDir $outputDir
    if ($LASTEXITCODE -ne 0) {
        throw "converter failed"
    }

    $jsonPath = Get-ChildItem -Path $outputDir -Filter "aiearbudmemory-converted-backup-*.json" | Select-Object -First 1
    if (-not $jsonPath) {
        throw "converted JSON file was not created"
    }
    $reportPath = Join-Path $outputDir "raw_db_backup_conversion_report.txt"
    if (-not (Test-Path -LiteralPath $reportPath)) {
        throw "conversion report was not created"
    }

    $json = Get-Content -Path $jsonPath.FullName -Raw -Encoding UTF8 | ConvertFrom-Json
    if (@($json.domains).Count -ne 1) { throw "domains count mismatch" }
    if (@($json.sessions).Count -ne 1) { throw "sessions count mismatch" }
    if (@($json.session_summaries).Count -ne 1) { throw "session_summaries count mismatch" }
    if (@($json.open_questions).Count -ne 1) { throw "open_questions count mismatch" }
    if (@($json.output_artifacts).Count -ne 1) { throw "output_artifacts count mismatch" }
    if (@($json.turns).Count -ne 1) { throw "turns count mismatch" }
    if (@($json.memory_cards).Count -ne 1) { throw "memory_cards count mismatch" }
    if (@($json.rag_events).Count -ne 1) { throw "rag_events count mismatch" }
    if (@($json.beta_events).Count -ne 1) { throw "beta_events count mismatch" }

    if ($json.domains[0].name -ne "AI earbud") { throw "domain content mismatch" }
    if ($json.turns[0].content -ne "We build a Bluetooth earbud AI assistant") { throw "turn content mismatch" }
    if ($json.memory_cards[0].user_pinned -ne $true) { throw "user_pinned was not converted to boolean true" }
    if ($json.memory_cards[0].is_archived -ne $false) { throw "is_archived was not converted to boolean false" }

    $serialized = Get-Content -Path $jsonPath.FullName -Raw -Encoding UTF8
    if ($serialized -match "Secret Provider|secret-alias|provider_configs|embeddings") {
        throw "converted JSON leaked provider config or embedding data"
    }

    $report = Get-Content -Path $reportPath -Raw -Encoding UTF8
    if ($report -notmatch "exports_provider_configs=False") { throw "report missing provider omission evidence" }
    if ($report -notmatch "exports_embedding_vectors=False") { throw "report missing embedding omission evidence" }
    if ($report -notmatch "conversion_status=passed") { throw "report missing success status" }

    Write-Host "Raw DB backup conversion self-test passed"
} finally {
    Remove-Item -LiteralPath $workDir -Recurse -Force -ErrorAction SilentlyContinue
    Remove-Item Env:AEM_TEST_DB_PATH -ErrorAction SilentlyContinue
}
