<?php
// Runs on every start: creates the first admin from ADMIN_LOGIN / ADMIN_PASSWORD only when no admin exists yet.
require __DIR__ . '/../app/core.php';
if (val("SELECT 1 FROM users WHERE role='admin' LIMIT 1")) exit(0);
$l = strtolower(env('ADMIN_LOGIN')); $p = env('ADMIN_PASSWORD');
if ($l === '' || strlen($p) < 8 || $p === 'ChangeMe12345') { fwrite(STDERR, "[support] NO ADMIN YET: set ADMIN_LOGIN and ADMIN_PASSWORD (min 8 chars, not the example one) in .env, then restart.\n"); exit(0); }
q('INSERT INTO users(role,name,login,pass_hash,created_at) VALUES(?,?,?,?,?)', ['admin', 'Support Admin', $l, password_hash($p, PASSWORD_BCRYPT), time()]);
echo "[support] admin '$l' created\n";
