<?php
declare(strict_types=1);
require __DIR__ . '/../app/core.php';

$uri = rawurldecode(parse_url($_SERVER['REQUEST_URI'] ?? '/', PHP_URL_PATH) ?: '/');
$method = $_SERVER['REQUEST_METHOD'];

/* App-only backend: no operational web admin console. */
if ($uri === '/') { header('Content-Type: text/plain; charset=utf-8'); echo 'Brand SMS Support API'; exit; }
if ($uri === '/healthz') { header('Content-Type: text/plain'); echo 'ok'; exit; }
header('X-Content-Type-Options: nosniff');
header('Referrer-Policy: no-referrer');
if (!str_starts_with($uri, '/api/')) { http_response_code(404); echo 'Not found'; exit; }

try {
    if (rate('ip:' . client_ip(), 600, 60)) fail('Too many requests, slow down', 429, 'rate_limited');
    $path = substr($uri, 5);
    $seg = array_values(array_filter(explode('/', trim($path, '/')), fn($s) => $s !== ''));
    $routeParts = [];
    foreach ($seg as $s) { if (ctype_digit($s)) break; $routeParts[] = $s; }
    $route = $method . ' ' . implode('/', $routeParts);
    $arg = null;
    foreach ($seg as $s) if (ctype_digit($s)) { $arg = (int)$s; break; }
    require __DIR__ . '/../app/routes.php';
    fail('Unknown endpoint', 404, 'not_found');
} catch (Throwable $e) {
    error_log('[support] ' . $e->getMessage() . ' @' . $e->getFile() . ':' . $e->getLine());
    fail('Server error, please try again', 500, 'server_error');
}
