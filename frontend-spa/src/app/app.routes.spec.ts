import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter, withComponentInputBinding } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';

import { routes } from './app.routes';

describe('app routes', () => {
  async function navigate(url: string): Promise<HTMLElement> {
    TestBed.configureTestingModule({
      providers: [provideRouter(routes, withComponentInputBinding()), provideHttpClient(), provideHttpClientTesting()]
    });
    const harness = await RouterTestingHarness.create();
    await harness.navigateByUrl(url);
    return harness.routeNativeElement!;
  }

  it('should show the home page at /', async () => {
    expect((await navigate('/')).textContent).toContain('Books Manager');
  });

  it('should mount the authors feature at /authors', async () => {
    expect((await navigate('/authors')).querySelector('h1')?.textContent).toContain('Authors');
  });

  it('should mount the publications feature at /publications', async () => {
    expect((await navigate('/publications')).querySelector('h1')?.textContent).toContain('Publications');
  });

  it('should send unknown URLs to the home page', async () => {
    expect((await navigate('/nowhere')).textContent).toContain('Go to authors');
  });
});
