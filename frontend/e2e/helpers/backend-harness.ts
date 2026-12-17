import { ChildProcess, spawn, execFileSync } from 'node:child_process';
import crypto from 'node:crypto';
import fs from 'node:fs';
import http from 'node:http';
import net from 'node:net';
import os from 'node:os';
import path from 'node:path';

export interface E2EEnvironment {
  readonly baseUrl: string;
  readonly username: string;
  readonly password: string;
  stop: () => Promise<void>;
}

const MIME_TYPES: Record<string, string> = {
  '.html': 'text/html; charset=utf-8',
  '.js': 'application/javascript; charset=utf-8',
  '.mjs': 'application/javascript; charset=utf-8',
  '.css': 'text/css; charset=utf-8',
  '.json': 'application/json; charset=utf-8',
  '.svg': 'image/svg+xml',
  '.png': 'image/png',
  '.ico': 'image/x-icon',
  '.woff2': 'font/woff2',
};

function findFreePort(): Promise<number> {
  return new Promise((resolve, reject) => {
    const server = net.createServer();
    server.unref();
    server.on('error', reject);
    server.listen(0, '127.0.0.1', () => {
      const addr = server.address();
      if (!addr || typeof addr === 'string') {
        server.close(() => reject(new Error('Failed to allocate free loopback port')));
        return;
      }
      const { port } = addr;
      server.close(() => resolve(port));
    });
  });
}

function findBackendJar(repoRoot: string): string {
  const targetDir = path.join(repoRoot, 'backend', 'target');
  const candidates = fs
    .readdirSync(targetDir)
    .filter((name) => name.endsWith('.jar') && !name.endsWith('.original'))
    .sort();
  if (candidates.length === 0) {
    throw new Error(
      `No executable Spring Boot JAR found under ${targetDir}. Run .\mvnw.cmd package first.`,
    );
  }
  return path.join(targetDir, candidates[0]);
}

function findMavenJar(groupSegments: string[], artifactId: string): string {
  const baseDir = path.join(os.homedir(), '.m2', 'repository', ...groupSegments, artifactId);
  if (!fs.existsSync(baseDir)) {
    throw new Error(`Could not locate ${artifactId} in ${baseDir}`);
  }
  const versions = fs.readdirSync(baseDir).sort().reverse();
  for (const version of versions) {
    const jarPath = path.join(baseDir, version, `${artifactId}-${version}.jar`);
    if (fs.existsSync(jarPath)) {
      return jarPath;
    }
  }
  throw new Error(`No ${artifactId} JAR found under ${baseDir}`);
}

function encodeBcryptHash(password: string, tempDir: string): string {
  const cryptoJar = findMavenJar(['org', 'springframework', 'security'], 'spring-security-crypto');
  const loggingJar = findMavenJar(['commons-logging'], 'commons-logging');
  const classpath = [cryptoJar, loggingJar].join(path.delimiter);
  const helperJava = path.join(tempDir, 'EncodeBcrypt.java');
  fs.writeFileSync(
    helperJava,
    [
      'import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;',
      'public class EncodeBcrypt {',
      '  public static void main(String[] args) {',
      '    System.out.print(new BCryptPasswordEncoder(6).encode(args[0]));',
      '  }',
      '}',
    ].join('\n'),
    'utf8',
  );
  const hash = execFileSync('java', ['-cp', classpath, helperJava, password], {
    encoding: 'utf8',
  }).trim();
  if (!hash.startsWith('$2') || hash.length !== 60) {
    throw new Error(`Unexpected BCrypt hash length/format produced (${hash.length})`);
  }
  return hash;
}

async function waitForHealth(
  backendPort: number,
  proc: ChildProcess,
  logs: string[],
): Promise<void> {
  const deadline = Date.now() + 90_000;
  let lastError = 'not started';
  while (Date.now() < deadline) {
    if (proc.exitCode !== null) {
      throw new Error(
        `Backend exited early with code ${proc.exitCode}:\n${logs.slice(-40).join('')}`,
      );
    }
    try {
      const response = await fetch(`http://127.0.0.1:${backendPort}/actuator/health`);
      if (response.ok) {
        const body = (await response.json()) as { status?: string };
        if (body.status === 'UP') {
          return;
        }
      }
      lastError = `HTTP ${response.status}`;
    } catch (err) {
      lastError = err instanceof Error ? err.message : String(err);
    }
    await new Promise((r) => setTimeout(r, 400));
  }
  throw new Error(
    `Timed out waiting for backend health (${lastError}):\n${logs.slice(-40).join('')}`,
  );
}

function startSpaProxyServer(
  distDir: string,
  backendPort: number,
  port: number,
): Promise<http.Server> {
  return new Promise((resolve, reject) => {
    const server = http.createServer((req, res) => {
      const reqUrl = req.url ?? '/';
      if (reqUrl.startsWith('/api/') || reqUrl === '/api' || reqUrl.startsWith('/actuator')) {
        const proxyReq = http.request(
          {
            hostname: '127.0.0.1',
            port: backendPort,
            path: reqUrl,
            method: req.method,
            headers: {
              ...req.headers,
              host: `127.0.0.1:${backendPort}`,
            },
          },
          (proxyRes) => {
            res.writeHead(proxyRes.statusCode ?? 502, proxyRes.headers);
            proxyRes.pipe(res, { end: true });
          },
        );
        proxyReq.on('error', (err) => {
          if (!res.headersSent) {
            res.writeHead(502, { 'Content-Type': 'application/json' });
          }
          res.end(JSON.stringify({ code: 'PROXY_ERROR', message: err.message }));
        });
        req.pipe(proxyReq, { end: true });
        return;
      }

      const rawPath = reqUrl.split('?')[0];
      const safeRelPath = path.normalize(rawPath).replace(/^(\.\.[/\\])+/, '');
      let candidate = path.join(
        distDir,
        safeRelPath === '\\' || safeRelPath === '/' ? 'index.html' : safeRelPath,
      );
      if (!fs.existsSync(candidate) || fs.statSync(candidate).isDirectory()) {
        candidate = path.join(distDir, 'index.html');
      }
      const ext = path.extname(candidate).toLowerCase();
      res.writeHead(200, { 'Content-Type': MIME_TYPES[ext] ?? 'application/octet-stream' });
      fs.createReadStream(candidate).pipe(res);
    });

    server.on('error', reject);
    server.listen(port, '127.0.0.1', () => resolve(server));
  });
}

/**
 * Boots the real Spring Boot JAR with an isolated temporary SQLite database and an ephemeral
 * static+proxy server over frontend/dist/acme-salary-frontend/browser.
 */
export async function startIsolatedE2EEnvironment(options: {
  readonly seedOnStartup: boolean;
}): Promise<E2EEnvironment> {
  const frontendDir = path.resolve(__dirname, '..', '..');
  const repoRoot = path.resolve(frontendDir, '..');
  const distDir = path.join(frontendDir, 'dist', 'acme-salary-frontend', 'browser');
  if (!fs.existsSync(path.join(distDir, 'index.html'))) {
    throw new Error(`Missing production build under ${distDir}. Run npm run build first.`);
  }

  const jarPath = findBackendJar(repoRoot);
  const tempDir = fs.mkdtempSync(path.join(os.tmpdir(), 'acme-e2e-'));
  const dbPath = path.join(tempDir, 'salary-e2e.db').replace(/\\/g, '/');
  const backendPort = await findFreePort();
  const webPort = await findFreePort();

  const username = 'e2e.reviewer';
  const password = `AcmeE2E-${crypto.randomUUID()}!`;
  const passwordHash = encodeBcryptHash(password, tempDir);

  const logs: string[] = [];
  const backendProc = spawn(
    'java',
    [
      '-jar',
      jarPath,
      `--server.port=${backendPort}`,
      '--server.address=127.0.0.1',
      `--spring.datasource.url=jdbc:sqlite:${dbPath}`,
      `--acme.seed.on-startup=${options.seedOnStartup ? 'true' : 'false'}`,
      '--acme.security.demo-accounts.enabled=false',
      `--acme.security.reviewer.username=${username}`,
      `--acme.security.reviewer.password-hash=${passwordHash}`,
    ],
    {
      cwd: repoRoot,
      stdio: ['ignore', 'pipe', 'pipe'],
    },
  );

  backendProc.stdout.on('data', (chunk: Buffer) => logs.push(chunk.toString('utf8')));
  backendProc.stderr.on('data', (chunk: Buffer) => logs.push(chunk.toString('utf8')));

  let webServer: http.Server | null = null;
  try {
    await waitForHealth(backendPort, backendProc, logs);
    webServer = await startSpaProxyServer(distDir, backendPort, webPort);
  } catch (err) {
    backendProc.kill();
    fs.rmSync(tempDir, { recursive: true, force: true });
    throw err;
  }

  return {
    baseUrl: `http://127.0.0.1:${webPort}`,
    username,
    password,
    stop: async () => {
      if (webServer) {
        const srv = webServer;
        srv.closeAllConnections();
        await new Promise<void>((resolve) => srv.close(() => resolve()));
      }
      if (backendProc.exitCode === null && backendProc.pid) {
        if (process.platform === 'win32') {
          try {
            execFileSync('taskkill', ['/PID', String(backendProc.pid), '/T', '/F'], {
              stdio: 'ignore',
            });
          } catch {
            backendProc.kill('SIGKILL');
          }
        } else {
          backendProc.kill();
        }
        await new Promise<void>((resolve) => {
          if (backendProc.exitCode !== null) {
            resolve();
            return;
          }
          const timer = setTimeout(() => {
            if (backendProc.exitCode === null) {
              backendProc.kill('SIGKILL');
            }
            resolve();
          }, 5000);
          backendProc.once('exit', () => {
            clearTimeout(timer);
            resolve();
          });
        });
      }
      backendProc.stdout.destroy();
      backendProc.stderr.destroy();
      for (let attempt = 0; attempt < 25; attempt++) {
        try {
          fs.rmSync(tempDir, { recursive: true, force: true });
          return;
        } catch (err) {
          if (attempt === 24) {
            throw err;
          }
          await new Promise((r) => setTimeout(r, 200));
        }
      }
    },
  };
}
