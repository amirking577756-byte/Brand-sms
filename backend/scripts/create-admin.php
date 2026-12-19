<?php
// php scripts/create-admin.php <login> <password> ["Full name"]   -> creates (or resets) the admin account
require __DIR__ . '/../app/core.php';
[$_, $login, $pass] = $argv + [null, null, null];
$name = $argv[3] ?? 'Support Admin';
if (!$login || !$pass || strlen($pass) < 8) { fwrite(STDERR, "Usage: php scripts/create-admin.php <login> <password(min 8)> [name]\n"); exit(1); }
$login = strtolower($login);
if (val('SELECT 1 FROM users WHERE login=?', [$login])) {
    q("UPDATE users SET pass_hash=?, role='admin', blocked=0 WHERE login=?", [password_hash($pass, PASSWORD_BCRYPT), $login]);
    echo "Admin '$login' password reset.\n";
} else {
    q('INSERT INTO users(role,name,login,pass_hash,created_at) VALUES(?,?,?,?,?)', ['admin', $name, $login, password_hash($pass, PASSWORD_BCRYPT), time()]);
    echo "Admin '$login' created.\n";
}
