<?php
/* Route table. $route like "POST auth/login", $arg = numeric id in the path. */

switch ($route) {

/* =================== AUTH (users + staff) =================== */
case 'POST auth/register': {
    fail('Account creation is managed by the administrator.', 403, 'registration_disabled');
    if (rate('reg:' . client_ip(), 10, 3600)) fail('Too many sign-ups from this network. Try later.', 429, 'rate_limited');
    $name = str_in('name', 60); $phone = norm_phone(str_in('phone', 20)); $user = str_in('panel_username', 60); $pass = body()['password'] ?? '';
    if (mb_strlen($name) < 2) fail('Please enter your name', 422, 'bad_name');
    if (strlen($phone) < 8 || strlen($phone) > 16) fail('Please enter a valid phone number', 422, 'bad_phone');
    if (!is_string($pass) || strlen($pass) < 6 || strlen($pass) > 100) fail('Password must be at least 6 characters', 422, 'bad_password');
    if (val('SELECT 1 FROM users WHERE login=?', [$phone])) fail('This phone number is already registered. Please login.', 409, 'exists');
    q('INSERT INTO users(role,name,phone,username,login,pass_hash,created_at,last_seen) VALUES(?,?,?,?,?,?,?,?)',
      ['user', $name, $phone, $user, $phone, password_hash($pass, PASSWORD_BCRYPT), time(), time()]);
    $id = (int)db()->lastInsertId();
    conv_for_user($id);
    ok(['token' => make_token($id, str_in('device', 80)), 'user' => ['id' => $id, 'name' => $name, 'phone' => $phone, 'role' => 'user']]);
}
case 'POST auth/login': {
    $login = norm_phone(str_in('phone', 40)) ?: strtolower(str_in('username', 40));
    if ($login === '') $login = strtolower(str_in('login', 40));
    $pass = body()['password'] ?? '';
    $k = 'lf:' . $login . ':' . client_ip();
    if (rate_peek($k, 8)) fail('Too many failed attempts. Try again in 10 minutes.', 429, 'rate_limited');
    $u = row('SELECT * FROM users WHERE login=? OR login=?', [$login, preg_replace('/[^0-9+]/', '', $login) ?: $login]);
    $good = $u && is_string($pass) && password_verify($pass, $u['pass_hash']);
    if (!$good) { rate($k, 8, 600); fail('Wrong phone/username or password', 401, 'bad_credentials'); }
    if ($u['blocked']) fail('This account is blocked. Contact the administrator.', 403, 'blocked');
    if ($u['role'] === 'user') conv_for_user((int)$u['id']);
    ok(['token' => make_token((int)$u['id'], str_in('device', 80)), 'user' => ['id' => (int)$u['id'], 'name' => $u['name'], 'phone' => $u['phone'], 'role' => $u['role']]]);
}
case 'POST auth/logout': {
    $u = auth(); $t = bearer();
    q('DELETE FROM sessions WHERE token_hash=?', [hash('sha256', $t)]);
    q('UPDATE users SET fcm_token=NULL WHERE id=? AND fcm_token=?', [$u['id'], str_in('fcm_token', 400)]);
    ok();
}
case 'GET me': {
    $u = auth();
    ok(['user' => ['id' => (int)$u['id'], 'name' => $u['name'], 'phone' => $u['phone'], 'role' => $u['role'], 'avatar_url' => $u['avatar_file'] ? '/api/avatar/' . (int)$u['id'] : null]]);
}
case 'POST me/fcm': {
    $u = auth();
    $t = str_in('fcm_token', 400);
    if ($t !== '') { q('UPDATE users SET fcm_token=NULL WHERE fcm_token=? AND id<>?', [$t, $u['id']]); q('UPDATE users SET fcm_token=? WHERE id=?', [$t, $u['id']]); }
    ok();
}
case 'POST me/password': {
    $u = auth();
    $old = body()['old_password'] ?? ''; $new = body()['new_password'] ?? '';
    if (!is_string($old) || !password_verify($old, $u['pass_hash'])) fail('Current password is wrong', 403, 'bad_credentials');
    if (!is_string($new) || strlen($new) < 6) fail('New password must be at least 6 characters', 422, 'bad_password');
    q('UPDATE users SET pass_hash=? WHERE id=?', [password_hash($new, PASSWORD_BCRYPT), $u['id']]);
    q('DELETE FROM sessions WHERE user_id=? AND token_hash<>?', [$u['id'], hash('sha256', bearer())]);
    ok();
}

/* =================== BROADCAST =================== */
case 'GET broadcasts': {
    auth(['user', 'agent', 'admin']);
    $list = rows('SELECT id,body,created_at FROM broadcasts WHERE active=1 ORDER BY id DESC LIMIT 100');
    ok(['broadcasts' => array_map(fn($b) => ['id'=>(int)$b['id'], 'text'=>(string)$b['body'], 'time'=>(int)$b['created_at']], $list)]);
}
case 'POST me/avatar': {
    $u = auth();
    $img = save_attachment();
    if (!$img || !str_starts_with((string)$img['mime'], 'image/')) { if ($img && is_file(DATA . '/uploads/' . basename($img['file']))) @unlink(DATA . '/uploads/' . basename($img['file'])); fail('Please select an image', 415, 'image_required'); }
    q('UPDATE users SET avatar_file=?,avatar_mime=? WHERE id=?', [$img['file'], $img['mime'], $u['id']]);
    ok(['avatar_url' => '/api/avatar/' . (int)$u['id']]);
}
case 'GET avatar': {
    $u = auth();
    $x = row('SELECT avatar_file,avatar_mime FROM users WHERE id=?', [$arg]);
    if (!$x || !$x['avatar_file'] || (!is_staff($u) && (int)$arg !== (int)$u['id'])) fail('Not found', 404, 'not_found');
    $f = DATA . '/uploads/' . basename($x['avatar_file']);
    if (!is_file($f)) fail('Not found', 404, 'not_found');
    header_remove('Content-Type'); header('Content-Type: ' . ($x['avatar_mime'] ?: 'image/jpeg')); header('Cache-Control: private, max-age=3600'); header('Content-Length: ' . filesize($f)); readfile($f); exit;
}


case 'GET broadcast/latest': {
    auth(['user', 'agent', 'admin']);
    $b = row('SELECT id,body,created_at FROM broadcasts WHERE active=1 ORDER BY id DESC LIMIT 1');
    if ($b) $b['text'] = $b['body'];
    ok(['broadcast' => $b ? ['id'=>(int)$b['id'], 'text'=>(string)$b['body'], 'time'=>(int)$b['created_at']] : null]);
}
case 'POST admin/broadcast': {
    auth(['admin']);
    $text = str_in('text', 2000);
    if ($text === '') fail('Broadcast message is empty', 422, 'empty');
    $now = time();
    q('INSERT INTO broadcasts(body,created_at,active) VALUES(?,?,1)', [$text, $now]);
    $id = (int)db()->lastInsertId();
    push_to_all('Brand SMS Support', $text, ['type'=>'broadcast', 'broadcast_id'=>(string)$id]);
    ok(['broadcast'=>['id'=>$id, 'text'=>$text, 'time'=>$now]]);
}
case 'GET live-update/latest': {
    auth(['user', 'agent', 'admin']);
    $b = row('SELECT body,updated_at FROM live_updates WHERE id=1');
    ok(['live_update' => $b && trim((string)$b['body']) !== '' ? ['text'=>(string)$b['body'], 'time'=>(int)$b['updated_at']] : null]);
}
case 'POST admin/live-update': {
    auth(['admin']);
    $text = str_in('text', 500);
    if ($text === '') fail('Live update is empty', 422, 'empty');
    $now = time();
    q('INSERT INTO live_updates(id,body,updated_at) VALUES(1,?,?) ON CONFLICT(id) DO UPDATE SET body=excluded.body,updated_at=excluded.updated_at', [$text, $now]);
    ok(['live_update'=>['text'=>$text,'time'=>$now]]);
}

/* =================== USER CHAT =================== */
case 'GET messages': {
    $u = auth(['user']);
    $c = conv_for_user((int)$u['id']);
    $after = (int)($_GET['after_id'] ?? 0);
    $before = (int)($_GET['before_id'] ?? 0);
    $limit = max(1, min(100, (int)($_GET['limit'] ?? 50)));
    if ($before > 0) {                       // older page (scroll up)
        $r = array_reverse(rows('SELECT * FROM messages WHERE conv_id=? AND id<? AND NOT EXISTS (SELECT 1 FROM deleted_messages d WHERE d.conv_id=messages.conv_id AND d.message_id=messages.id) ORDER BY id DESC LIMIT ?', [$c['id'], $before, $limit]));
        ok(['messages' => array_map('msg_json', $r), 'has_more' => count($r) === $limit]);
    }
    if ($after === 0 && !isset($_GET['after_id'])) {   // first load: latest page
        mark_delivered((int)$c['id'], 'user');
        $r = array_reverse(rows('SELECT * FROM messages WHERE conv_id=? AND NOT EXISTS (SELECT 1 FROM deleted_messages d WHERE d.conv_id=messages.conv_id AND d.message_id=messages.id) ORDER BY id DESC LIMIT ?', [$c['id'], $limit]));
        ok(['messages' => array_map('msg_json', $r), 'has_more' => count($r) === $limit, 'status_updates' => [], 'typing' => false,
            'conv_status' => $c['status'], 'unread' => (int)$c['unread_user'], 'server_ts' => time()]);
    }
    $p = poll_payload($c, 'user', $after, (int)($_GET['status_ts'] ?? 0));
    $p['unread'] = (int)val('SELECT unread_user FROM conversations WHERE id=?', [$c['id']]);
    ok($p);
}
case 'POST messages': {
    $u = auth(['user']);
    if ($u['blocked']) fail('Your account is blocked', 403, 'blocked');
    if (rate('send:' . $u['id'], 40, 60)) fail('You are sending too fast', 429, 'rate_limited');
    $c = conv_for_user((int)$u['id']);
    $text = str_in('text', 4000);
    $img = save_image();
    if ($text === '' && !$img) fail('Message is empty', 422, 'empty');
    $m = add_message($c, 'user', (int)$u['id'], $text, $img, str_in('client_id', 64));
    ok(['message' => msg_json($m)]);
}
case 'POST messages/delete': {
    $u = auth(['user']); $id = (int)$arg;
    $m = $id ? row('SELECT * FROM messages WHERE id=? AND sender_role=? AND sender_id=?', [$id, 'user', $u['id']]) : null;
    if (!$m) fail('Message not found', 404, 'not_found');
    log_message_delete($m);
    q('DELETE FROM reactions WHERE message_id=?', [$id]); q('DELETE FROM messages WHERE id=?', [$id]); ok();
}
case 'POST messages/reaction': {
    $u = auth(['user']); $id = (int)$arg; $emoji = mb_substr(str_in('reaction', 12), 0, 12);
    if (!$id || !$emoji) fail('Reaction is required', 422, 'bad_request');
    if (!row('SELECT id FROM messages WHERE id=?', [$id])) fail('Message not found', 404, 'not_found');
    q('INSERT OR REPLACE INTO reactions(message_id,user_id,emoji) VALUES(?,?,?)', [$id, $u['id'], $emoji]); ok();
}
case 'POST read': {
    $u = auth(['user']);
    $c = conv_for_user((int)$u['id']);
    mark_read((int)$c['id'], 'user', (int)(body()['up_to_id'] ?? PHP_INT_MAX));
    ok();
}
case 'POST typing': {
    $u = auth(['user']);
    q('UPDATE conversations SET user_typing_at=? WHERE user_id=?', [time(), $u['id']]);
    ok();
}

/* =================== FILE (image) =================== */
case 'GET file': {
    $u = auth();
    $m = $arg ? row('SELECT m.att_file,m.att_mime,c.user_id FROM messages m JOIN conversations c ON c.id=m.conv_id WHERE m.id=?', [$arg]) : null;
    if (!$m || !$m['att_file']) fail('Not found', 404, 'not_found');
    if (!is_staff($u) && (int)$m['user_id'] !== (int)$u['id']) fail('Not allowed', 403, 'forbidden');
    $f = DATA . '/uploads/' . basename($m['att_file']);
    if (!is_file($f)) fail('Not found', 404, 'not_found');
    header_remove('Content-Type'); header('Content-Type: ' . ($m['att_mime'] ?: 'application/octet-stream'));
    $downloadName = basename((string)$m['att_file']);
    $stored = row('SELECT att_name FROM messages WHERE id=?', [$arg]);
    if ($stored && !empty($stored['att_name'])) $downloadName = str_replace(["\"", "\r", "\n"], '_', (string)$stored['att_name']);
    header('Content-Disposition: inline; filename="' . addcslashes($downloadName, '\\"') . '"');
    header('X-Content-Type-Options: nosniff');
    header('Cache-Control: private, max-age=86400'); header('Content-Length: ' . filesize($f));
    readfile($f); exit;
}

/* =================== STAFF (agents + admin) =================== */
case 'GET staff/inbox': {
    auth(['agent', 'admin']);
    $w = ['1=1']; $p = [];
    $f = $_GET['filter'] ?? 'all';
    if ($f === 'open') $w[] = "c.status='open'";
    if ($f === 'closed') $w[] = "c.status='closed'";
    if ($f === 'unread') $w[] = 'c.unread_agent>0';
    $s = trim((string)($_GET['q'] ?? ''));
    if ($s !== '') { $w[] = '(u.name LIKE ? OR u.phone LIKE ? OR u.username LIKE ?)'; $like = '%' . str_replace(['%', '_'], ['\\%', '\\_'], $s) . '%'; array_push($p, $like, $like, $like); }
    $list = rows("SELECT c.id,c.status,c.last_msg_at,c.last_preview,c.unread_agent,c.user_typing_at,u.id uid,u.name,u.phone,u.username,u.last_seen,u.blocked
                  FROM conversations c JOIN users u ON u.id=c.user_id WHERE " . implode(' AND ', $w) . " ORDER BY c.last_msg_at DESC, c.id DESC LIMIT 200", $p);
    $now = time();
    foreach ($list as &$r) { $r['typing'] = $now - (int)$r['user_typing_at'] < 6; $r['online'] = $now - (int)$r['last_seen'] < 45; unset($r['user_typing_at']); }
    $tot = row("SELECT COALESCE(SUM(unread_agent),0) unread, SUM(status='open') open_n, COUNT(*) total FROM conversations");
    ok(['conversations' => $list, 'unread_total' => (int)$tot['unread'], 'open' => (int)$tot['open_n'], 'total' => (int)$tot['total']]);
}
case 'GET staff/chat': {
    auth(['agent', 'admin']);
    $c = $arg ? row('SELECT c.*,u.name,u.phone,u.username,u.last_seen,u.blocked,u.created_at joined FROM conversations c JOIN users u ON u.id=c.user_id WHERE c.id=?', [$arg]) : null;
    if (!$c) fail('Chat not found', 404, 'not_found');
    $after = (int)($_GET['after_id'] ?? 0);
    $before = (int)($_GET['before_id'] ?? 0);
    $limit = max(1, min(100, (int)($_GET['limit'] ?? 50)));
    if ($before > 0) {
        $r = array_reverse(rows('SELECT * FROM messages WHERE conv_id=? AND id<? AND NOT EXISTS (SELECT 1 FROM deleted_messages d WHERE d.conv_id=messages.conv_id AND d.message_id=messages.id) ORDER BY id DESC LIMIT ?', [$c['id'], $before, $limit]));
        ok(['messages' => array_map('msg_json', $r), 'has_more' => count($r) === $limit]);
    }
    if (!isset($_GET['after_id'])) {
        mark_delivered((int)$c['id'], 'agent');
        $r = array_reverse(rows('SELECT * FROM messages WHERE conv_id=? AND NOT EXISTS (SELECT 1 FROM deleted_messages d WHERE d.conv_id=messages.conv_id AND d.message_id=messages.id) ORDER BY id DESC LIMIT ?', [$c['id'], $limit]));
        $p = ['messages' => array_map('msg_json', $r), 'has_more' => count($r) === $limit, 'status_updates' => [], 'typing' => false, 'conv_status' => $c['status'], 'server_ts' => time()];
    } else {
        $p = poll_payload($c, 'agent', $after, (int)($_GET['status_ts'] ?? 0));
    }
    $p['user'] = ['id' => (int)$c['user_id'], 'name' => $c['name'], 'phone' => $c['phone'], 'panel_username' => $c['username'], 'last_seen' => (int)$c['last_seen'],
                  'online' => time() - (int)$c['last_seen'] < 45, 'blocked' => (bool)$c['blocked'], 'joined' => (int)$c['joined']];
    ok($p);
}
case 'POST staff/send': {
    $a = auth(['agent', 'admin']);
    $c = $arg ? row('SELECT * FROM conversations WHERE id=?', [$arg]) : null;
    if (!$c) fail('Chat not found', 404, 'not_found');
    $text = str_in('text', 4000);
    $img = save_image();
    if ($text === '' && !$img) fail('Message is empty', 422, 'empty');
    $m = add_message($c, 'agent', (int)$a['id'], $text, $img, str_in('client_id', 64));
    push_to_user((int)$c['user_id'], 'Brand SMS Support', $text !== '' ? mb_substr($text, 0, 120) : '📷 Photo', ['type' => 'message', 'conv_id' => $c['id'], 'message_id' => $m['id']]);
    ok(['message' => msg_json($m)]);
}
case 'POST staff/message/delete': {
    $a = auth(['agent', 'admin']); $id = (int)$arg;
    $m = $id ? row('SELECT * FROM messages WHERE id=?', [$id]) : null;
    if ($m && $a['role'] !== 'admin' && $m['sender_role'] !== 'agent') $m = null;
    if (!$m) fail('Message not found', 404, 'not_found');
    log_message_delete($m);
    q('DELETE FROM reactions WHERE message_id=?', [$id]); q('DELETE FROM messages WHERE id=?', [$id]); ok();
}
case 'POST staff/message/reaction': {
    $a = auth(['agent', 'admin']); $id = (int)$arg; $emoji = mb_substr(str_in('reaction', 12), 0, 12);
    if (!$id || !$emoji) fail('Reaction is required', 422, 'bad_request');
    if (!row('SELECT id FROM messages WHERE id=?', [$id])) fail('Message not found', 404, 'not_found');
    q('INSERT OR REPLACE INTO reactions(message_id,user_id,emoji) VALUES(?,?,?)', [$id, $a['id'], $emoji]); ok();
}
case 'POST staff/read': {
    auth(['agent', 'admin']);
    $c = $arg ? row('SELECT id FROM conversations WHERE id=?', [$arg]) : null;
    if (!$c) fail('Chat not found', 404, 'not_found');
    mark_read((int)$c['id'], 'agent', (int)(body()['up_to_id'] ?? PHP_INT_MAX));
    ok();
}
case 'POST staff/typing': {
    auth(['agent', 'admin']);
    if ($arg) q('UPDATE conversations SET agent_typing_at=? WHERE id=?', [time(), $arg]);
    ok();
}
case 'POST staff/status': {
    auth(['agent', 'admin']);
    $s = str_in('status', 10);
    if (!in_array($s, ['open', 'closed'], true) || !$arg) fail('Bad request', 422, 'bad_request');
    q('UPDATE conversations SET status=? WHERE id=?', [$s, $arg]);
    ok();
}
case 'POST staff/block': {
    auth(['agent', 'admin']);
    $b = !empty(body()['blocked']) ? 1 : 0;
    $u = $arg ? row('SELECT u.id FROM conversations c JOIN users u ON u.id=c.user_id WHERE c.id=? AND u.role=?', [$arg, 'user']) : null;
    if (!$u) fail('Chat not found', 404, 'not_found');
    q('UPDATE users SET blocked=? WHERE id=?', [$b, $u['id']]);
    if ($b) q('DELETE FROM sessions WHERE user_id=?', [$u['id']]);
    ok();
}
case 'GET staff/canned': { auth(['agent', 'admin']); ok(['items' => rows('SELECT id,title,body FROM canned ORDER BY title')]); }
case 'POST staff/canned': {
    auth(['agent', 'admin']);
    $t = str_in('title', 60); $b = str_in('body', 1000);
    if ($t === '' || $b === '') fail('Title and text are required', 422, 'bad_request');
    q('INSERT INTO canned(title,body) VALUES(?,?)', [$t, $b]);
    ok(['id' => (int)db()->lastInsertId()]);
}
case 'POST staff/canned-delete': {
    auth(['agent', 'admin']);
    if ($arg) q('DELETE FROM canned WHERE id=?', [$arg]);
    ok();
}

/* ---- admin only: manage support agents ---- */
case 'GET admin/agents': {
    auth(['admin']);
    ok(['agents' => rows("SELECT id,role,name,login,blocked,last_seen FROM users WHERE role IN ('agent','admin') ORDER BY id")]);
}
case 'POST admin/agents': {
    auth(['admin']);
    $name = str_in('name', 60); $login = strtolower(str_in('login', 40)); $pass = body()['password'] ?? '';
    if ($name === '' || !preg_match('/^[a-z0-9._-]{3,40}$/', $login)) fail('Name and a login (3-40 letters/numbers) are required', 422, 'bad_request');
    if (!is_string($pass) || strlen($pass) < 8) fail('Password must be at least 8 characters', 422, 'bad_password');
    if (val('SELECT 1 FROM users WHERE login=?', [$login])) fail('This login already exists', 409, 'exists');
    q('INSERT INTO users(role,name,login,pass_hash,created_at) VALUES(?,?,?,?,?)', ['agent', $name, $login, password_hash($pass, PASSWORD_BCRYPT), time()]);
    ok(['id' => (int)db()->lastInsertId()]);
}
case 'POST admin/agent-delete': {
    $me = auth(['admin']);
    if ($arg && $arg !== (int)$me['id']) { q("DELETE FROM sessions WHERE user_id=?", [$arg]); q("DELETE FROM users WHERE id=? AND role='agent'", [$arg]); }
    ok();
}

/* ---- admin only: manage app users whose accounts are issued by support ---- */
case 'GET admin/users': {
    auth(['admin']);
    ok(['users' => rows("SELECT id,name,username,login,blocked,created_at,last_seen FROM users WHERE role='user' ORDER BY id DESC")]);
}
case 'POST admin/users': {
    auth(['admin']);
    $name = str_in('name', 60); $login = strtolower(str_in('username', 40)); $pass = body()['password'] ?? '';
    if ($name === '' || !preg_match('/^[a-z0-9._-]{3,40}$/', $login)) fail('Name and username (3-40 letters/numbers) are required', 422, 'bad_request');
    if (!is_string($pass) || strlen($pass) < 8) fail('Password must be at least 8 characters', 422, 'bad_password');
    if (val('SELECT 1 FROM users WHERE login=?', [$login])) fail('This username already exists', 409, 'exists');
    q('INSERT INTO users(role,name,username,login,pass_hash,created_at,last_seen) VALUES(?,?,?,?,?,?,?)', ['user', $name, $login, $login, password_hash($pass, PASSWORD_BCRYPT), time(), time()]);
    $id = (int)db()->lastInsertId(); conv_for_user($id);
    ok(['id' => $id]);
}
case 'POST admin/user-password': {
    auth(['admin']);
    $id = (int)$arg; $pass = body()['password'] ?? '';
    if (!$id || !is_string($pass) || strlen($pass) < 8) fail('User and password are required (minimum 8 characters)', 422, 'bad_password');
    if (!val("SELECT 1 FROM users WHERE id=? AND role='user'", [$id])) fail('User not found', 404, 'not_found');
    q('UPDATE users SET pass_hash=? WHERE id=?', [password_hash($pass, PASSWORD_BCRYPT), $id]);
    q('DELETE FROM sessions WHERE user_id=?', [$id]);
    ok();
}
}
