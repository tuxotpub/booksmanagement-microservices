// Serves the two remotes and the shell together (Ctrl+C stops all three).
// The shell loads the remotes at runtime from the URLs in projects/shell/public/federation.manifest.json.
// Optional argument: the shell's serve configuration, e.g. "gateway" (proxies /api to the gateway). The remotes need
// none: their pages run in the shell, so their API calls go to the shell's dev server.
import { spawn } from 'node:child_process';

const shellConfiguration = process.argv[2];
const serveArgs = project =>
  project === 'shell' && shellConfiguration
    ? ['ng', 'serve', project, '--configuration', shellConfiguration]
    : ['ng', 'serve', project];
const children = ['authors', 'publications', 'shell'].map(project =>
  spawn('npx', serveArgs(project), { stdio: 'inherit' })
);
const stop = () => children.forEach(child => child.kill('SIGINT'));
process.on('SIGINT', stop);
process.on('SIGTERM', stop);
children.forEach(child => child.on('exit', code => { if (code) { stop(); process.exitCode = code; } }));
