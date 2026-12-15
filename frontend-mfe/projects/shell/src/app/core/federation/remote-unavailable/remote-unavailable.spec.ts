import { TestBed } from '@angular/core/testing';

import { RELOAD_PAGE, RemoteUnavailable } from './remote-unavailable';

describe('RemoteUnavailable', () => {
  it('should name the remote and reload the page on demand', async () => {
    const reload = vi.fn();
    TestBed.configureTestingModule({ imports: [RemoteUnavailable], providers: [{ provide: RELOAD_PAGE, useValue: reload }] });
    const fixture = TestBed.createComponent(RemoteUnavailable);
    fixture.componentRef.setInput('remoteName', 'authors');
    await fixture.whenStable();
    const element = fixture.nativeElement as HTMLElement;
    expect(element.textContent).toContain('The authors module could not be loaded.');
    element.querySelector('button')!.click();
    expect(reload).toHaveBeenCalled();
  });
});
