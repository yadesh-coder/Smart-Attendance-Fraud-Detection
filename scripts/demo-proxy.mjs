/**
 * Protected same-origin reverse proxy for temporary Smart Attendance live demonstrations.
 * Zero external npm dependencies (uses Node.js built-ins only).
 *
 * - Serves the local production frontend build (SPA fallback to index.html).
 * - Protects all access behind an HTTP-only session cookie passcode gate.
 * - Forwards ONLY approved public /api/** routes to the loopback API Gateway (127.0.0.1:8081).
 * - Blocks internal service routes, /api/fraud/evaluate, /actuator/**, and /eureka/**.
 * - Never logs secrets, passwords, cookies, JWTs, biometric payloads, or raw GPS coordinates.
 */
import crypto from 'node:crypto';
import fs from 'node:fs';
import http from 'node:http';
import path from 'node:path';

const PORT = Number(process.env.DEMO_PROXY_PORT || 4173);
const BIND_HOST = '127.0.0.1';
const GATEWAY_ORIGIN = process.env.DEMO_GATEWAY_URL || 'http://127.0.0.1:8081';
const DIST_DIR = path.resolve(process.env.DEMO_DIST_DIR || path.join(process.cwd(), 'frontend', 'dist'));
const PASSCODE = (process.env.DEMO_GATE_PASSCODE || '').trim();
const ALLOWED_HOST = (process.env.DEMO_ALLOWED_HOST || '').trim().toLowerCase();
const ALLOW_BIOMETRIC = String(process.env.DEMO_ALLOW_BIOMETRIC || 'false').trim().toLowerCase() === 'true';
const COOKIE_NAME = 'sa_demo_gate';

if (!PASSCODE || PASSCODE.length < 8) {
  console.error('ERROR: DEMO_GATE_PASSCODE must be set (minimum 8 characters).');
  process.exit(1);
}

const SESSION_TOKEN = crypto.createHmac('sha256', PASSCODE).update('smart-attendance-demo-gate-v1').digest('hex');

const MIME_TYPES = {
  '.html': 'text/html; charset=utf-8',
  '.js': 'text/javascript; charset=utf-8',
  '.mjs': 'text/javascript; charset=utf-8',
  '.css': 'text/css; charset=utf-8',
  '.json': 'application/json; charset=utf-8',
  '.svg': 'image/svg+xml',
  '.png': 'image/png',
  '.jpg': 'image/jpeg',
  '.jpeg': 'image/jpeg',
  '.ico': 'image/x-icon',
  '.woff2': 'font/woff2',
};

const BLOCKED_API_PREFIXES = [
  '/api/attendance/internal',
  '/api/faculty/internal',
  '/api/student/internal',
  '/api/fraud/evaluate',
  '/api/student/enrollment/face',
  '/api/student/enrollment/device',
  '/api/ml',
  '/actuator',
  '/eureka',
];

const BIOMETRIC_API_PREFIXES = [
  '/api/student/face',
  '/api/ml/face',
];

function constantTimeEquals(a, b) {
  const bufA = Buffer.from(String(a || ''), 'utf8');
  const bufB = Buffer.from(String(b || ''), 'utf8');
  if (bufA.length !== bufB.length) return false;
  return crypto.timingSafeEqual(bufA, bufB);
}

function setSecurityHeaders(res) {
  res.setHeader('X-Content-Type-Options', 'nosniff');
  res.setHeader('X-Frame-Options', 'DENY');
  res.setHeader('Referrer-Policy', 'strict-origin-when-cross-origin');
  res.setHeader('Permissions-Policy', 'camera=(self), geolocation=(self), microphone=()');
}

function isAllowedHost(hostHeader) {
  const clean = String(hostHeader || '').split(':')[0].trim().toLowerCase();
  if (!clean) return false;
  if (clean === '127.0.0.1' || clean === 'localhost') return true;
  if (ALLOWED_HOST && clean === ALLOWED_HOST) return true;
  if (clean.endsWith('.trycloudflare.com')) return true;
  return false;
}

function parseCookies(cookieHeader) {
  const out = {};
  for (const part of String(cookieHeader || '').split(';')) {
    const idx = part.indexOf('=');
    if (idx > 0) {
      out[part.slice(0, idx).trim()] = decodeURIComponent(part.slice(idx + 1).trim());
    }
  }
  return out;
}

function isAuthorized(req) {
  const cookies = parseCookies(req.headers.cookie);
  return constantTimeEquals(cookies[COOKIE_NAME], SESSION_TOKEN);
}

function renderGatePage(errorMsg = '') {
  return `<!doctype html>
<html lang="en">
<head>
  <meta charset="utf-8" />
  <meta name="viewport" content="width=device-width,initial-scale=1" />
  <title>Smart Attendance — Protected Demo Access</title>
  <style>
    body{margin:0;min-height:100vh;display:flex;align-items:center;justify-content:center;background:#0B0D0E;color:#F5F5F5;font-family:Inter,system-ui,sans-serif;padding:16px}
    .card{width:100%;max-width:380px;background:#17191B;border:1px solid #303236;border-radius:16px;padding:28px;box-sizing:border-box}
    h1{font-size:20px;margin:0 0 8px}
    p{font-size:13px;color:#A1A1AA;margin:0 0 20px;line-height:1.5}
    label{display:block;font-size:12px;color:#D4D4D8;margin-bottom:6px;font-weight:600}
    input{width:100%;box-sizing:border-box;padding:10px 12px;border-radius:10px;border:1px solid #303236;background:#0B0D0E;color:#F5F5F5;font-size:14px;margin-bottom:14px}
    button{width:100%;padding:11px 14px;border-radius:10px;border:none;background:#D4FF00;color:#0B0D0E;font-weight:700;font-size:14px;cursor:pointer}
    .err{background:rgba(248,113,113,.1);border:1px solid rgba(248,113,113,.35);color:#F87171;font-size:12px;padding:10px;border-radius:8px;margin-bottom:14px}
  </style>
</head>
<body>
  <div class="card">
    <h1>Protected Live Demonstration</h1>
    <p>Enter the session demonstration passcode to access the isolated Smart Attendance testing environment.</p>
    ${errorMsg ? `<div class="err">${errorMsg}</div>` : ''}
    <form method="POST" action="/__demo_gate">
      <label for="passcode">Demonstration Passcode</label>
      <input id="passcode" name="passcode" type="password" required autocomplete="off" />
      <button type="submit">Enter Demonstration</button>
    </form>
  </div>
</body>
</html>`;
}

function proxyToGateway(req, res) {
  const target = new URL(req.url, GATEWAY_ORIGIN);
  const reqHost = String(req.headers.host || '').split(':')[0].trim().toLowerCase();
  const forwardHeaders = {
    ...req.headers,
    host: target.host,
    'x-forwarded-host': req.headers.host || '',
    'x-forwarded-proto': 'https',
  };
  // Reject cross-origin requests; strip same-origin Origin header so loopback
  // api-gateway strict CORS allowlist does not 403 same-origin tunnel POSTs.
  if (req.headers.origin) {
    try {
      const originHost = new URL(req.headers.origin).hostname.toLowerCase();
      if (originHost === reqHost) {
        delete forwardHeaders.origin;
      }
    } catch {
      // Leave malformed Origin header for upstream rejection
    }
  }
  const proxyReq = http.request(
    {
      hostname: target.hostname,
      port: target.port,
      path: target.pathname + target.search,
      method: req.method,
      headers: forwardHeaders,
      timeout: 30000,
    },
    (proxyRes) => {
      setSecurityHeaders(res);
      res.writeHead(proxyRes.statusCode || 502, proxyRes.headers);
      proxyRes.pipe(res, { end: true });
    }
  );
  proxyReq.on('timeout', () => {
    proxyReq.destroy();
    if (!res.headersSent) {
      res.writeHead(504, { 'Content-Type': 'application/json' });
      res.end(JSON.stringify({ status: 504, message: 'Gateway timeout during demonstration request.' }));
    }
  });
  proxyReq.on('error', () => {
    if (!res.headersSent) {
      res.writeHead(502, { 'Content-Type': 'application/json' });
      res.end(JSON.stringify({ status: 502, message: 'Local backend gateway is currently unreachable.' }));
    }
  });
  req.pipe(proxyReq, { end: true });
}

function serveStatic(req, res, pathname) {
  const decoded = decodeURIComponent(pathname);
  const safePath = path.normalize(decoded).replace(/^(\.\.[/\\])+/, '');
  let filePath = path.join(DIST_DIR, safePath === '/' ? 'index.html' : safePath);
  if (!filePath.startsWith(DIST_DIR)) {
    res.writeHead(403);
    res.end('Forbidden');
    return;
  }
  if (!fs.existsSync(filePath) || fs.statSync(filePath).isDirectory()) {
    filePath = path.join(DIST_DIR, 'index.html');
  }
  const ext = path.extname(filePath).toLowerCase();
  res.writeHead(200, {
    'Content-Type': MIME_TYPES[ext] || 'application/octet-stream',
    'Cache-Control': ext === '.html' ? 'no-cache, no-store, must-revalidate' : 'public, max-age=3600',
  });
  fs.createReadStream(filePath).pipe(res);
}

const server = http.createServer((req, res) => {
  setSecurityHeaders(res);

  if (!isAllowedHost(req.headers.host)) {
    res.writeHead(403, { 'Content-Type': 'text/plain' });
    res.end('Host not allowed.');
    return;
  }

  const parsedUrl = new URL(req.url || '/', 'http://127.0.0.1');
  const pathname = parsedUrl.pathname;

  // Gate submission endpoint
  if (pathname === '/__demo_gate' && req.method === 'POST') {
    const chunks = [];
    req.on('data', (c) => chunks.push(c));
    req.on('end', () => {
      const form = new URLSearchParams(Buffer.concat(chunks).toString('utf8'));
      if (constantTimeEquals(form.get('passcode') || '', PASSCODE)) {
        res.writeHead(303, {
          Location: '/',
          'Set-Cookie': `${COOKIE_NAME}=${encodeURIComponent(SESSION_TOKEN)}; HttpOnly; Secure; SameSite=Lax; Path=/; Max-Age=28800`,
        });
        res.end();
      } else {
        res.writeHead(401, { 'Content-Type': 'text/html; charset=utf-8' });
        res.end(renderGatePage('Incorrect demonstration passcode.'));
      }
    });
    return;
  }

  // Always block internal/sensitive backend endpoints regardless of gate state
  const lowerPath = pathname.toLowerCase();
  if (BLOCKED_API_PREFIXES.some((p) => lowerPath.startsWith(p))) {
    res.writeHead(403, { 'Content-Type': 'application/json' });
    res.end(JSON.stringify({ status: 403, message: 'Forbidden: Internal endpoint is not accessible via demonstration proxy.' }));
    return;
  }

  // Keep biometric processing private by default until model usage permissions are established
  if (!ALLOW_BIOMETRIC && BIOMETRIC_API_PREFIXES.some((p) => lowerPath.startsWith(p))) {
    res.writeHead(403, { 'Content-Type': 'application/json' });
    res.end(JSON.stringify({ status: 403, message: 'Biometric processing is disabled in this demonstration proxy.' }));
    return;
  }

  if (!isAuthorized(req)) {
    if (pathname.startsWith('/api/')) {
      res.writeHead(401, { 'Content-Type': 'application/json' });
      res.end(JSON.stringify({ status: 401, message: 'Demonstration passcode required.' }));
      return;
    }
    res.writeHead(200, { 'Content-Type': 'text/html; charset=utf-8', 'Cache-Control': 'no-store' });
    res.end(renderGatePage());
    return;
  }

  if (pathname.startsWith('/api/')) {
    proxyToGateway(req, res);
    return;
  }

  serveStatic(req, res, pathname);
});

server.listen(PORT, BIND_HOST, () => {
  console.log(`DEMO_PROXY_LISTENING=http://${BIND_HOST}:${PORT} UPSTREAM=${GATEWAY_ORIGIN} DIST=${DIST_DIR}`);
});
