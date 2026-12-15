import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';

import { AuthSession, AuthUser, StaticSession } from '../../../shared';
import { Header } from './header';

describe('Header', () => {
  async function render(user: AuthUser | null) {
    const session = new StaticSession(user);
    TestBed.configureTestingModule({
      imports: [Header],
      providers: [provideRouter([]), { provide: AuthSession, useValue: session }]
    });
    const fixture = TestBed.createComponent(Header);
    await fixture.whenStable();
    const element = fixture.nativeElement as HTMLElement;
    const button = (label: string) => Array.from(element.querySelectorAll('button')).find(b => b.textContent?.trim() === label);
    return { session, element, button };
  }

  it('should link to the home page and to both features', async () => {
    const { element } = await render(null);
    const links = Array.from(element.querySelectorAll('a')).map(a => a.getAttribute('href'));
    expect(links).toEqual(['/', '/authors', '/publications']);
  });

  it('should offer sign-in when signed out', async () => {
    const { session, button } = await render(null);
    const login = vi.spyOn(session, 'login');
    button('Sign in')!.click();
    expect(login).toHaveBeenCalled();
  });

  it('should show the librarian and sign-out', async () => {
    const { session, element, button } = await render({ name: 'Libby Rarian', librarian: true });
    const logout = vi.spyOn(session, 'logout');
    expect(element.querySelector('.user')?.textContent).toContain('Libby Rarian');
    expect(element.querySelector('.role')?.textContent).toContain('Librarian');
    expect(button('Sign in')).toBeUndefined();
    button('Sign out')!.click();
    expect(logout).toHaveBeenCalled();
  });

  it('should show no role badge to a user who is not a librarian', async () => {
    const { element } = await render({ name: 'Reader', librarian: false });
    expect(element.querySelector('.role')).toBeNull();
  });
});
