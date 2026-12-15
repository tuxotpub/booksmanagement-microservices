import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { Routes, provideRouter, withComponentInputBinding } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';

import { routes } from './app.routes';
import { LOAD_REMOTE_MODULE, LoadRemoteModule } from './core/federation/remote-routes';

@Component({ template: '<p>author list from the remote</p>' })
class FakeAuthorList {}

describe('shell routes', () => {
  let loadRemoteModule: ReturnType<typeof vi.fn>;

  async function navigate(url: string): Promise<HTMLElement> {
    TestBed.configureTestingModule({
      providers: [
        provideRouter(routes, withComponentInputBinding()),
        { provide: LOAD_REMOTE_MODULE, useValue: loadRemoteModule as unknown as LoadRemoteModule }
      ]
    });
    const harness = await RouterTestingHarness.create();
    await harness.navigateByUrl(url);
    return harness.routeNativeElement!;
  }

  beforeEach(() => {
    const authorRoutes: Routes = [{ path: '', component: FakeAuthorList }];
    loadRemoteModule = vi.fn((remoteName: string) => remoteName === 'authors'
      ? Promise.resolve({ AUTHOR_ROUTES: authorRoutes })
      : Promise.reject(new Error('remote down')));
  });

  it('should show the home page at /', async () => {
    expect((await navigate('/')).textContent).toContain('Books Manager');
    expect(loadRemoteModule).not.toHaveBeenCalled();
  });

  it('should mount the routes exposed by the authors remote at /authors', async () => {
    expect((await navigate('/authors')).textContent).toContain('author list from the remote');
    expect(loadRemoteModule).toHaveBeenCalledWith('authors', './routes');
  });

  it('should show "not available" for every URL of a remote that cannot be loaded', async () => {
    const page = await navigate('/publications/3/edit');
    expect(loadRemoteModule).toHaveBeenCalledWith('publications', './routes');
    expect(page.textContent).toContain('The publications module could not be loaded.');
  });

  it('should show "not available" when the remote does not expose the expected routes', async () => {
    loadRemoteModule.mockResolvedValue({ SOMETHING_ELSE: [] });
    expect((await navigate('/authors')).textContent).toContain('The authors module could not be loaded.');
  });

  it('should send unknown URLs to the home page', async () => {
    expect((await navigate('/nowhere')).textContent).toContain('Go to authors');
  });
});
