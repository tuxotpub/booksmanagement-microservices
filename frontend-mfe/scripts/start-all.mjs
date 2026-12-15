// Serves the two remotes and the shell together (Ctrl+C stops all three).
// The shell loads the remotes at runtime from the URLs in projects/shell/public/federation.manifest.json.
import { spawn } from 'node:child_process';

const children = ['authors', 'publications', 'shell'].map(project =>
  spawn('npx', ['ng', 'serve', project], { stdio: 'inherit' })
);
const stop = () => children.forEach(child => child.kill('SIGINT'));
process.on('SIGINT', stop);
process.on('SIGTERM', stop);
children.forEach(child => child.on('exit', code => { if (code) { stop(); process.exitCode = code; } }));
