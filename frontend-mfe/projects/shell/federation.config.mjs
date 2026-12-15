import { withNativeFederation, fromPackageJson, mappingsFromWorkspace } from '@angular-architects/native-federation/config';

/**
 * Host: loads the remotes listed in federation.manifest.json at runtime (see main.ts, app.routes.ts).
 * Angular, Material, RxJS and @bm/shared are shared with the remotes, so they load once.
 */
export default withNativeFederation({
  name: 'shell',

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
