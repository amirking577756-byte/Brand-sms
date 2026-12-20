<?php
declare(strict_types=1);
/* Brand SMS Support — core helpers (DB, auth, rate limit, responses, push). */

define('ROOT', dirname(__DIR__));
define('DATA', ROOT . '/data');
date_default_timezone_set('UTC');

function env(string $k, string $d = ''): string { $v = getenv($k); return $v === false || $v === '' ? $d : $v; }

function load_env(): void {
    $f = ROOT . '/.env';
    if (!is_file($f)) return;
    foreach (file($f, FILE_IGNORE_NEW_LINES | FILE_SKIP_EMPTY_LINES) as $l) {
        $l = trim($l);
        if ($l === '' || $l[0] === '#' || !str_contains($l, '=')) continue;
        [$k, $v] = explode('=', $l, 2);
        $k = trim($k); $v = trim($v, " \t\"'");
        if (getenv($k) === false) putenv("$k=$v");
    }
}
load_env();

function db(): PDO {
    static $pdo = null;
    if ($pdo) return $pdo;
    if (!is_dir(DATA)) @mkdir(DATA, 0775, true);
    foreach (['uploads', 'cache'] as $d) if (!is_dir(DATA . "/$d")) @mkdir(DATA . "/$d", 0775, true);
    $pdo = new PDO('sqlite:' . DATA . '/support.sqlite', null, null, [
        PDO::ATTR_ERRMODE => PDO::ERRMODE_EXCEPTION,
        PDO::ATTR_DEFAULT_FETCH_MODE => PDO::FETCH_ASSOC,
    ]);
    $pdo->exec('PRAGMA busy_timeout=8000');
    $pdo->exec('PRAGMA synchronous=NORMAL');
    if ((int)$pdo->query('PRAGMA user_version')->fetchColumn() < 1) {
        $pdo->exec('PRAGMA journal_mode=WAL');
        $pdo->exec("
        CREATE TABLE IF NOT EXISTS users(
          id INTEGER PRIMARY KEY, role TEXT NOT NULL DEFAULT 'user', name TEXT NOT NULL,
          phone TEXT UNIQUE, username TEXT, login TEXT UNIQUE, pass_hash TEXT NOT NULL,
          fcm_token TEXT, blocked INTEGER NOT NULL DEFAULT 0, created_at INTEGER NOT NULL, last_seen INTEGER NOT NULL DEFAULT 0);
        CREATE TABLE IF NOT EXISTS sessions(
          token_hash TEXT PRIMARY KEY, user_id INTEGER NOT NULL, device TEXT, created_at INTEGER NOT NULL, last_used INTEGER NOT NULL);
        CREATE INDEX IF NOT EXISTS ix_sess_user ON sessions(user_id);
        CREATE TABLE IF NOT EXISTS conversations(
          id INTEGER PRIMARY KEY, user_id INTEGER NOT NULL UNIQUE, status TEXT NOT NULL DEFAULT 'open',
          last_msg_id INTEGER NOT NULL DEFAULT 0, last_msg_at INTEGER NOT NULL DEFAULT 0, last_preview TEXT NOT NULL DEFAULT '',
          unread_agent INTEGER NOT NULL DEFAULT 0, unread_user INTEGER NOT NULL DEFAULT 0,
          user_typing_at INTEGER NOT NULL DEFAULT 0, agent_typing_at INTEGER NOT NULL DEFAULT 0, created_at INTEGER NOT NULL);
        CREATE INDEX IF NOT EXISTS ix_conv_last ON conversations(last_msg_at DESC);
        CREATE TABLE IF NOT EXISTS messages(
          id INTEGER PRIMARY KEY, conv_id INTEGER NOT NULL, sender_role TEXT NOT NULL, sender_id INTEGER NOT NULL,
          body TEXT NOT NULL DEFAULT '', att_file TEXT, att_name TEXT, att_mime TEXT, att_w INTEGER, att_h INTEGER, client_id TEXT,
          created_at INTEGER NOT NULL, delivered_at INTEGER, read_at INTEGER, updated_at INTEGER NOT NULL);
        CREATE INDEX IF NOT EXISTS ix_msg_conv ON messages(conv_id, id);
        CREATE INDEX IF NOT EXISTS ix_msg_upd ON messages(conv_id, updated_at);
        CREATE UNIQUE INDEX IF NOT EXISTS ux_msg_client ON messages(conv_id, sender_role, client_id) WHERE client_id IS NOT NULL;
        CREATE TABLE IF NOT EXISTS canned(id INTEGER PRIMARY KEY, title TEXT NOT NULL, body TEXT NOT NULL);
        CREATE TABLE IF NOT EXISTS broadcasts(id INTEGER PRIMARY KEY, body TEXT NOT NULL, created_at INTEGER NOT NULL, active INTEGER NOT NULL DEFAULT 1);
        CREATE TABLE IF NOT EXISTS hits(k TEXT PRIMARY KEY, n INTEGER NOT NULL, exp INTEGER NOT NULL) WITHOUT ROWID;
        ");
        $pdo->exec('PRAGMA user_version = 1');
    }
    if ((int)$pdo->query('PRAGMA user_version')->fetchColumn() < 2) {
        $pdo->exec('CREATE TABLE IF NOT EXISTS reactions(message_id INTEGER NOT NULL, user_id INTEGER NOT NULL, emoji TEXT NOT NULL, PRIMARY KEY(message_id,user_id))');
        $pdo->exec('PRAGMA user_version = 2');
    }
    if ((int)$pdo->query('PRAGMA user_version')->fetchColumn() < 3) {
        $pdo->exec('CREATE TABLE IF NOT EXISTS deleted_messages(conv_id INTEGER NOT NULL, message_id INTEGER NOT NULL, deleted_at INTEGER NOT NULL, PRIMARY KEY(conv_id,message_id))');
        $pdo->exec('CREATE INDEX IF NOT EXISTS ix_deleted_conv_time ON deleted_messages(conv_id, deleted_at)');
        $pdo->exec('PRAGMA user_version = 3');
    }
    if ((int)$pdo->query('PRAGMA user_version')->fetchColumn() < 4) {
        $cols = $pdo->query('PRAGMA table_info(messages)')->fetchAll(PDO::FETCH_COLUMN, 1);
        if (!in_array('att_name', $cols, true)) $pdo->exec('ALTER TABLE messages ADD COLUMN att_name TEXT');
        $pdo->exec('PRAGMA user_version = 4');
    }
    if ((int)$pdo->query('PRAGMA user_version')->fetchColumn() < 5) {
        $pdo->exec('CREATE TABLE IF NOT EXISTS broadcasts(id INTEGER PRIMARY KEY, body TEXT NOT NULL, created_at INTEGER NOT NULL, active INTEGER NOT NULL DEFAULT 1)');
        $pdo->exec('PRAGMA user_version = 5');
    }
    if ((int)$pdo->query('PRAGMA user_version')->fetchColumn() < 6) {
        $cols = $pdo->query('PRAGMA table_info(users)')->fetchAll(PDO::FETCH_COLUMN, 1);
        if (!in_array('avatar_file', $cols, true)) $pdo->exec('ALTER TABLE users ADD COLUMN avatar_file TEXT');
        if (!in_array('avatar_mime', $cols, true)) $pdo->exec('ALTER TABLE users ADD COLUMN avatar_mime TEXT');
        $pdo->exec('PRAGMA user_version = 6');
    }
    if ((int)$pdo->query('PRAGMA user_version')->fetchColumn() < 7) {
        $pdo->exec('CREATE TABLE IF NOT EXISTS live_updates(id INTEGER PRIMARY KEY CHECK(id=1), body TEXT NOT NULL DEFAULT \'\', updated_at INTEGER NOT NULL DEFAULT 0)');
        $pdo->exec("INSERT OR IGNORE INTO live_updates(id,body,updated_at) VALUES(1,'',0)");
        $pdo->exec('PRAGMA user_version = 7');
    }
    return $pdo;
}

function q(string $sql, array $p = []): PDOStatement { $s = db()->prepare($sql); $s->execute($p); return $s; }
function row(string $sql, array $p = []): ?array { $r = q($sql, $p)->fetch(); return $r ?: null; }
function rows(string $sql, array $p = []): array { return q($sql, $p)->fetchAll(); }
function val(string $sql, array $p = []) { return q($sql, $p)->fetchColumn(); }

function out($data, int $code = 200): never {
    http_response_code($code);
    header('Content-Type: application/json; charset=utf-8');
    header('Cache-Control: no-store');
    $b = json_encode($data, JSON_UNESCAPED_UNICODE | JSON_UNESCAPED_SLASHES);
    if (strlen($b) > 1024 && function_exists('gzencode') && stripos($_SERVER['HTTP_ACCEPT_ENCODING'] ?? '', 'gzip') !== false) {
        $b = gzencode($b, 4); header('Content-Encoding: gzip'); header('Vary: Accept-Encoding');
    }
    header('Content-Length: ' . strlen($b));
    echo $b; exit;
}
function ok(array $d = []): never { out(['ok' => true] + $d); }
function fail(string $msg, int $code = 400, string $err = ''): never { out(['ok' => false, 'error' => $err ?: 'error', 'message' => $msg], $code); }

function body(): array {
    static $b = null;
    if ($b !== null) return $b;
    $raw = file_get_contents('php://input');
    $j = ($raw !== '' && str_contains($_SERVER['CONTENT_TYPE'] ?? '', 'json')) ? json_decode($raw, true) : null;
    return $b = is_array($j) ? $j : $_POST;
}
function str_in(string $k, int $max = 200): string {
    $v = body()[$k] ?? '';
    return is_string($v) ? mb_substr(trim($v), 0, $max) : '';
}

function client_ip(): string {
    $ip = $_SERVER['REMOTE_ADDR'] ?? '0.0.0.0';
    $private = filter_var($ip, FILTER_VALIDATE_IP, FILTER_FLAG_NO_PRIV_RANGE | FILTER_FLAG_NO_RES_RANGE) === false;
    if ($private || env('TRUST_PROXY_HEADERS') === '1') {
        foreach (['HTTP_CF_CONNECTING_IP', 'HTTP_X_REAL_IP'] as $h) {
            $v = $_SERVER[$h] ?? '';
            if ($v !== '' && filter_var($v, FILTER_VALIDATE_IP)) return $v;
        }
    }
    return $ip;
}

/** Fixed-window counter. Returns true when the limit is exceeded. */
function rate(string $key, int $max, int $window): bool {
    $now = time();
    q('DELETE FROM hits WHERE exp<?', [$now]) ; 
    $r = row('SELECT n FROM hits WHERE k=?', [$key]);
    if (!$r) { q('INSERT OR REPLACE INTO hits(k,n,exp) VALUES(?,1,?)', [$key, $now + $window]); return false; }
    q('UPDATE hits SET n=n+1 WHERE k=?', [$key]);
    return $r['n'] + 1 > $max;
}
function rate_peek(string $key, int $max): bool {
    $r = row('SELECT n FROM hits WHERE k=? AND exp>?', [$key, time()]);
    return $r && $r['n'] >= $max;
}

/* ---------- auth ---------- */
function make_token(int $uid, string $device = ''): string {
    $t = bin2hex(random_bytes(32));
    q('INSERT INTO sessions(token_hash,user_id,device,created_at,last_used) VALUES(?,?,?,?,?)',
      [hash('sha256', $t), $uid, mb_substr($device, 0, 80), time(), time()]);
    return $t;
}
function bearer(): string {
    $h = $_SERVER['HTTP_AUTHORIZATION'] ?? $_SERVER['REDIRECT_HTTP_AUTHORIZATION'] ?? '';
    if (preg_match('/^Bearer\s+([a-f0-9]{64})$/i', $h, $m)) return $m[1];
    $t = $_GET['token'] ?? '';
    return is_string($t) && preg_match('/^[a-f0-9]{64}$/i', $t) ? $t : '';
}
function auth(?array $roles = null): array {
    static $u = null;
    if ($u === null) {
        $t = bearer();
        if ($t === '') fail('Login required', 401, 'unauthorized');
        $u = row('SELECT u.* FROM sessions s JOIN users u ON u.id=s.user_id WHERE s.token_hash=?', [hash('sha256', $t)]);
        if (!$u) fail('Session expired, please login again', 401, 'unauthorized');
        $now = time();
        if ($now - (int)$u['last_seen'] > 20) q('UPDATE users SET last_seen=? WHERE id=?', [$now, $u['id']]);
        $s = hash('sha256', $t);
        q('UPDATE sessions SET last_used=? WHERE token_hash=? AND last_used<?', [$now, $s, $now - 300]);
    }
    if ($roles && !in_array($u['role'], $roles, true)) fail('Not allowed', 403, 'forbidden');
    return $u;
}
function is_staff(array $u): bool { return in_array($u['role'], ['agent', 'admin'], true); }

function norm_phone(string $p): string { return preg_replace('/[^0-9+]/', '', $p) ?? ''; }

/* ---------- conversations / messages ---------- */
function conv_for_user(int $uid): array {
    $c = row('SELECT * FROM conversations WHERE user_id=?', [$uid]);
    if ($c) return $c;
    q('INSERT OR IGNORE INTO conversations(user_id,created_at) VALUES(?,?)', [$uid, time()]);
    return row('SELECT * FROM conversations WHERE user_id=?', [$uid]);
}

function status_of(array $m): string { return $m['read_at'] ? 'read' : ($m['delivered_at'] ? 'delivered' : 'sent'); }

function msg_json(array $m): array {
    $reaction = val('SELECT emoji FROM reactions WHERE message_id=? ORDER BY user_id LIMIT 1', [(int)$m['id']]) ?: '';
    return [
        'id' => (int)$m['id'], 'conv_id' => (int)$m['conv_id'], 'from' => $m['sender_role'] === 'user' ? 'user' : 'agent',
        'text' => $m['body'],
        'image' => ($m['att_file'] && str_starts_with((string)$m['att_mime'], 'image/')) ? ['url' => '/api/file/' . $m['id'], 'w' => (int)$m['att_w'], 'h' => (int)$m['att_h'], 'mime' => (string)$m['att_mime']] : null,
        'file' => $m['att_file'] ? ['url' => '/api/file/' . $m['id'], 'name' => (string)($m['att_name'] ?: basename((string)$m['att_file'])), 'mime' => (string)$m['att_mime']] : null,
        'client_id' => $m['client_id'], 'time' => (int)$m['created_at'], 'status' => status_of($m), 'reaction' => $reaction,
    ];
}

function save_attachment(): ?array {
    $f = !empty($_FILES['file']) && is_array($_FILES['file']) ? $_FILES['file'] : ($_FILES['image'] ?? null);
    if (!is_array($f)) return null;
    if ($f['error'] !== UPLOAD_ERR_OK) fail('File upload failed', 400, 'upload_failed');
    if ($f['size'] > 10 * 1024 * 1024) fail('File is too large (max 10 MB)', 413, 'too_large');
    $mime = function_exists('finfo_open') ? (finfo_file(finfo_open(FILEINFO_MIME_TYPE), $f['tmp_name']) ?: 'application/octet-stream') : ((string)($f['type'] ?? 'application/octet-stream'));
    if (in_array($mime, ['application/x-php', 'text/x-php', 'application/x-sh', 'application/x-executable'], true)) fail('This file type is not allowed', 415, 'bad_type');
    $info = @getimagesize($f['tmp_name']);
    $ext = strtolower(pathinfo((string)($f['name'] ?? ''), PATHINFO_EXTENSION));
    if ($info) { $ext = $ext ?: 'img'; }
    $ext = preg_match('/^[a-z0-9]{1,8}$/', $ext) ? $ext : 'bin';
    $original = basename((string)($f['name'] ?? 'Shared file'));
    $name = bin2hex(random_bytes(16)) . '.' . $ext;
    if (!move_uploaded_file($f['tmp_name'], DATA . '/uploads/' . $name)) fail('Could not save file', 500, 'save_failed');
    return ['file' => $name, 'name' => mb_substr($original, 0, 180), 'mime' => $mime, 'w' => $info ? (int)$info[0] : null, 'h' => $info ? (int)$info[1] : null];
}

function save_image(): ?array { return save_attachment(); }

function log_message_delete(array $m): void {
    q('INSERT OR REPLACE INTO deleted_messages(conv_id,message_id,deleted_at) VALUES(?,?,?)', [(int)$m['conv_id'], (int)$m['id'], time()]);
    q('DELETE FROM deleted_messages WHERE deleted_at<?', [time() - 86400]);
}

/** Insert a message (idempotent on client_id) and update the conversation. */
function add_message(array $conv, string $role, int $senderId, string $text, ?array $img, string $clientId): array {
    if ($clientId !== '') {
        $dup = row('SELECT * FROM messages WHERE conv_id=? AND sender_role=? AND client_id=?', [$conv['id'], $role, $clientId]);
        if ($dup) return $dup;
    }
    $now = time();
    $pdo = db();
    $pdo->beginTransaction();
    try {
        q('INSERT INTO messages(conv_id,sender_role,sender_id,body,att_file,att_name,att_mime,att_w,att_h,client_id,created_at,updated_at) VALUES(?,?,?,?,?,?,?,?,?,?,?,?)',
          [$conv['id'], $role, $senderId, $text, $img['file'] ?? null, $img['name'] ?? null, $img['mime'] ?? null, $img['w'] ?? null, $img['h'] ?? null, $clientId ?: null, $now, $now]);
        $id = (int)$pdo->lastInsertId();
        $prev = $text !== '' ? mb_substr($text, 0, 80) : '📷 Photo';
        if ($role === 'user') {
            q("UPDATE conversations SET last_msg_id=?,last_msg_at=?,last_preview=?,unread_agent=unread_agent+1,status='open',user_typing_at=0 WHERE id=?", [$id, $now, $prev, $conv['id']]);
        } else {
            q('UPDATE conversations SET last_msg_id=?,last_msg_at=?,last_preview=?,unread_user=unread_user+1,agent_typing_at=0 WHERE id=?', [$id, $now, $prev, $conv['id']]);
        }
        $pdo->commit();
    } catch (Throwable $e) { $pdo->rollBack(); throw $e; }
    return row('SELECT * FROM messages WHERE id=?', [$id]);
}

/** Mark the OTHER side's messages as delivered (called when a side fetches). */
function mark_delivered(int $convId, string $viewerRole): void {
    $other = $viewerRole === 'user' ? 'agent' : 'user';
    $now = time();
    q('UPDATE messages SET delivered_at=?,updated_at=? WHERE conv_id=? AND sender_role=? AND delivered_at IS NULL', [$now, $now, $convId, $other]);
}
function mark_read(int $convId, string $viewerRole, int $upTo): void {
    $other = $viewerRole === 'user' ? 'agent' : 'user';
    $now = time();
    q('UPDATE messages SET read_at=?,updated_at=?,delivered_at=COALESCE(delivered_at,?) WHERE conv_id=? AND sender_role=? AND read_at IS NULL AND id<=?', [$now, $now, $now, $convId, $other, $upTo]);
    $col = $viewerRole === 'user' ? 'unread_user' : 'unread_agent';
    q("UPDATE conversations SET $col=(SELECT COUNT(*) FROM messages WHERE conv_id=? AND sender_role=? AND read_at IS NULL) WHERE id=?", [$convId, $other, $convId]);
}

/** Shared by user + agent: new messages + status changes. */
function poll_payload(array $conv, string $viewerRole, int $afterId, int $statusTs): array {
    mark_delivered((int)$conv['id'], $viewerRole);
    $new = rows('SELECT * FROM messages WHERE conv_id=? AND id>? ORDER BY id LIMIT 200', [$conv['id'], $afterId]);
    $own = $viewerRole === 'user' ? 'user' : 'agent';
    $upd = [];
    if ($statusTs > 0) {
        foreach (rows('SELECT id,delivered_at,read_at FROM messages WHERE conv_id=? AND sender_role=? AND updated_at>=? AND id<=?', [$conv['id'], $own, $statusTs, max($afterId, 0)]) as $m) {
            $upd[] = ['id' => (int)$m['id'], 'status' => status_of($m)];
        }
    }
    $fresh = row('SELECT status,user_typing_at,agent_typing_at FROM conversations WHERE id=?', [$conv['id']]);
    $typingAt = (int)($viewerRole === 'user' ? $fresh['agent_typing_at'] : $fresh['user_typing_at']);
    return [
        'messages' => array_map('msg_json', $new),
        'deleted_ids' => array_map(fn($r) => (int)$r['message_id'], rows('SELECT message_id FROM deleted_messages WHERE conv_id=? AND deleted_at>? ORDER BY deleted_at', [(int)$conv['id'], time() - 86400])),
        'status_updates' => $upd,
        'typing' => time() - $typingAt < 6,
        'conv_status' => $fresh['status'],
        'server_ts' => time(),
    ];
}

/* ---------- push (Firebase Cloud Messaging HTTP v1, optional) ---------- */
function fcm_access_token(array $sa): ?string {
    $cache = DATA . '/cache/fcm_token.json';
    if (is_file($cache)) { $c = json_decode((string)file_get_contents($cache), true); if (($c['exp'] ?? 0) > time() + 60) return $c['token']; }
    $b64 = fn($s) => rtrim(strtr(base64_encode($s), '+/', '-_'), '=');
    $now = time();
    $h = $b64(json_encode(['alg' => 'RS256', 'typ' => 'JWT']));
    $c = $b64(json_encode(['iss' => $sa['client_email'], 'scope' => 'https://www.googleapis.com/auth/firebase.messaging', 'aud' => 'https://oauth2.googleapis.com/token', 'iat' => $now, 'exp' => $now + 3600]));
    if (!openssl_sign("$h.$c", $sig, $sa['private_key'], OPENSSL_ALGO_SHA256)) return null;
    $ch = curl_init('https://oauth2.googleapis.com/token');
    curl_setopt_array($ch, [CURLOPT_POST => true, CURLOPT_RETURNTRANSFER => true, CURLOPT_TIMEOUT => 4, CURLOPT_CONNECTTIMEOUT => 3,
        CURLOPT_POSTFIELDS => http_build_query(['grant_type' => 'urn:ietf:params:oauth:grant-type:jwt-bearer', 'assertion' => "$h.$c." . $b64($sig)])]);
    $r = json_decode((string)curl_exec($ch), true); curl_close($ch);
    if (empty($r['access_token'])) return null;
    @file_put_contents($cache, json_encode(['token' => $r['access_token'], 'exp' => $now + (int)($r['expires_in'] ?? 3000)]));
    return $r['access_token'];
}
function push_to_all(string $title, string $text, array $data = []): void {
    foreach (rows("SELECT id FROM users WHERE role IN ('user','agent') AND blocked=0") as $u) push_to_user((int)$u['id'], $title, $text, $data);
}
function push_to_user(int $uid, string $title, string $text, array $data = []): void {
    $path = env('FCM_SERVICE_ACCOUNT');
    if ($path === '' || !is_file($path) || !function_exists('curl_init')) return;
    $tok = val('SELECT fcm_token FROM users WHERE id=?', [$uid]);
    if (!$tok) return;
    $sa = json_decode((string)file_get_contents($path), true);
    if (!is_array($sa) || empty($sa['project_id'])) return;
    $at = fcm_access_token($sa);
    if (!$at) return;
    $payload = ['message' => ['token' => $tok, 'notification' => ['title' => $title, 'body' => $text],
        'data' => array_map('strval', $data), 'android' => ['priority' => 'HIGH', 'notification' => ['channel_id' => 'support_messages', 'sound' => 'default']]]];
    $ch = curl_init('https://fcm.googleapis.com/v1/projects/' . $sa['project_id'] . '/messages:send');
    curl_setopt_array($ch, [CURLOPT_POST => true, CURLOPT_RETURNTRANSFER => true, CURLOPT_TIMEOUT => 3, CURLOPT_CONNECTTIMEOUT => 2,
        CURLOPT_HTTPHEADER => ['Authorization: Bearer ' . $at, 'Content-Type: application/json'], CURLOPT_POSTFIELDS => json_encode($payload)]);
    $resp = curl_exec($ch); $code = (int)curl_getinfo($ch, CURLINFO_HTTP_CODE); curl_close($ch);
    if ($code === 404 || $code === 400 && str_contains((string)$resp, 'UNREGISTERED')) q('UPDATE users SET fcm_token=NULL WHERE id=?', [$uid]);
}
