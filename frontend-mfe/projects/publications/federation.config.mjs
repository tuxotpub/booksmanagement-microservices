import { withNativeFederation, fromPackageJson, mappingsFromWorkspace } from '@angular-architects/native-federation/config';

/**
 * Remote "publications": exposes its feature routes; the shell mounts them at /publications (see PUBLICATIONS_ROUTE).
 * Angular, Material, RxJS and @bm/shared are shared with the shell, so they load once.
 */
export default withNativeFederation({
  name: 'publications',

  exposes: {
    './routes': './projects/publications/src/app/features/publications/publications.routes.ts',
  },

  shared: fromPackageJson().patch(['@angular/*'], { includeSecondaries: { keepAll: true } }),

  sharedMappings: mappingsFromWorkspace({ singleton: true }).get(),

  // Node-only entry points (keepAll would otherwise bundle them for the browser).
  skip: ['rxjs/ajax', 'rxjs/fetch', 'rxjs/testing', 'rxjs/webSocket', '@angular/cdk/schematics', '@angular/material/schematics'],

  // https://native-federation.com/docs/v4/angular-adapter/configuration/
  features: {
    denseChunking: true,
    denseExternals: true,
    strictImports: false,
  },
});
