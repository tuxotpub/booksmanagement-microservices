/*
 * @bm/shared: stateless, feature-free code used by the shell and both remotes. It is a tsconfig path
 * mapping (no build step), shared at runtime as a federation singleton (see each federation.config.mjs).
 * Nothing in here may import from an application.
 */
export * from './api';
export * from './auth';
export * from './page';
export * from './routes';
export * from './reference-status';
export * from './save-errors';
export * from './validation';
