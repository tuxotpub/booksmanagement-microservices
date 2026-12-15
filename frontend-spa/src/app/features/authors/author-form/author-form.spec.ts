import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Router, provideRouter } from '@angular/router';
import { submit } from '@angular/forms/signals';
import { MockInstance } from 'vitest';

import { AuthSession, AuthUser, SAVE_FAILED_MESSAGE, StaticSession } from '../../../shared';
import { Author } from '../data/author';
import { blankAuthor } from '../data/author-resolver';
import { AuthorForm } from './author-form';

/** The response of a list endpoint whose only page is `content`. */
const pageOf = <T>(content: T[]) => ({ content, page: 0, size: 20, totalElements: content.length, totalPages: 1 });

const LIBRARIAN: AuthUser = { name: 'Libby', librarian: true };
const ISNI = '000000012146438X';
const BOB = '0000000121000032';

describe('AuthorForm', () => {
  /** Who is signed in: a librarian unless a test says otherwise. */
  let user: AuthUser | null = LIBRARIAN;
  let component: AuthorForm;
  let fixture: ComponentFixture<AuthorForm>;
  let httpMock: HttpTestingController;
  let navigate: MockInstance<Router['navigate']>;

  const element = () => fixture.nativeElement as HTMLElement;
  const text = () => element().textContent!;
  const input = (name: string) => element().querySelector<HTMLInputElement>(`input[name="author.${name}"]`)!;

  async function setup(author: Author, publications: object[] | null = [
    { isbn: 'isbn-1', title: 'First', description: 'd1', releaseDate: '01.07.2016', type: 'book' },
    { isbn: 'isbn-2', title: 'Second', description: null, releaseDate: null, type: null }
  ]): Promise<void> {
    TestBed.configureTestingModule({
      imports: [AuthorForm],
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting(), { provide: AuthSession, useValue: new StaticSession(user) }]
    });
    httpMock = TestBed.inject(HttpTestingController);
    navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    fixture = TestBed.createComponent(AuthorForm);
    component = fixture.componentInstance;
    // In the app the router binds the resolved `author` route data to this input.
    fixture.componentRef.setInput('author', author);
    fixture.detectChanges();
    const lookup = httpMock.expectOne('/api/books?page=0&size=100');
    if (publications === null) {
      lookup.flush(null, { status: 503, statusText: 'Unavailable' });
    } else {
      lookup.flush(pageOf(publications));
    }
    await fixture.whenStable();
  }

  function edit(changes: Partial<ReturnType<AuthorForm['model']>>): void {
    component.model.update(model => ({ ...model, ...changes }));
  }

  afterEach(() => {
    httpMock.verify();
    user = LIBRARIAN;
  });

  describe('create mode', () => {
    beforeEach(() => setup(blankAuthor()));

    it('should start empty in create mode', () => {
      expect(component.isCreate()).toBe(true);
      expect(text()).toContain('New author');
      expect(input('name').value).toBe('');
      expect(input('isni').disabled).toBe(false);
    });

    it('typing should update the model', () => {
      const name = input('name');
      name.value = 'Jane';
      name.dispatchEvent(new Event('input'));
      expect(component.model().name).toBe('Jane');
    });

    it('saving should POST, with trimmed fields, and show the new author', async () => {
      edit({ isni: ` ${ISNI} `, name: ' Jane ', surname: ' Doe ', email: 'jane@test.com', publicationIsbns: ['isbn-2', 'isbn-1', 'isbn-2'] });
      const saved = submit(component.authorForm);
      const req = httpMock.expectOne('/api/admin/authors');
      expect(req.request.method).toBe('POST');
      expect(req.request.body).toEqual({
        isni: ISNI, name: 'Jane', surname: 'Doe', email: 'jane@test.com', publications: [
          // with the details of publication-service, which the API takes for new references
          { isbn: 'isbn-2', title: 'Second', description: null, releaseDate: null, type: null },
          { isbn: 'isbn-1', title: 'First', description: 'd1', releaseDate: '01.07.2016', type: 'book' }
        ]
      });
      req.flush(req.request.body);
      expect(await saved).toBe(true);
      expect(navigate).toHaveBeenCalledWith(['/', 'authors', ISNI]);
    });

    it('clicking Save should submit the form', async () => {
      edit({ isni: ISNI, name: 'Jane', surname: 'Doe', email: 'jane@test.com' });
      await fixture.whenStable();
      Array.from(element().querySelectorAll('button')).find(b => b.textContent?.trim() === 'Save')!.click();
      httpMock.expectOne('/api/admin/authors').flush({ ...blankAuthor(), isni: ISNI });
      await fixture.whenStable();
      expect(navigate).toHaveBeenCalledWith(['/', 'authors', ISNI]);
    });

    it('Cancel should go back to the list', () => {
      const cancel = Array.from(element().querySelectorAll('a')).find(a => a.textContent?.trim() === 'Cancel');
      expect(cancel?.getAttribute('href')).toBe('/authors');
    });
  });

  describe('validation', () => {
    beforeEach(() => setup(blankAuthor()));

    it('should not POST without an ISNI', async () => {
      edit({ name: 'Jane' });
      expect(component.authorForm.isni().getError('required')).toBeDefined();
      expect(await submit(component.authorForm)).toBe(false);
      edit({ isni: '   ' });
      expect(component.authorForm.isni().getError('pattern')).toBeDefined();
      expect(await submit(component.authorForm)).toBe(false);
      httpMock.expectNone('/api/admin/authors');
      edit({ isni: 'any-isni' });
      expect(component.authorForm.isni().errors()).toEqual([]);
    });

    it('should not POST when the name is missing or blank', async () => {
      edit({ isni: ISNI });
      expect(component.authorForm.name().getError('required')).toBeDefined();
      expect(await submit(component.authorForm)).toBe(false);
      edit({ name: '   ' });
      expect(component.authorForm.name().getError('pattern')).toBeDefined();
      expect(await submit(component.authorForm)).toBe(false);
      httpMock.expectNone('/api/admin/authors');
    });

    it('should not POST when the surname or email is missing or blank', async () => {
      edit({ isni: ISNI, name: 'Jane' });
      expect(component.authorForm.surname().getError('required')).toBeDefined();
      expect(component.authorForm.email().getError('required')).toBeDefined();
      expect(await submit(component.authorForm)).toBe(false);
      edit({ surname: '   ', email: ' ' });
      expect(component.authorForm.surname().getError('pattern')).toBeDefined();
      expect(component.authorForm.email().getError('pattern')).toBeDefined();
      expect(await submit(component.authorForm)).toBe(false);
      httpMock.expectNone('/api/admin/authors');
    });

    it('should reject an invalid email and fields longer than 255 characters', () => {
      edit({ isni: ISNI, name: 'Jane', email: 'not-an-email', surname: 'x'.repeat(256) });
      expect(component.authorForm.email().getError('email')).toBeDefined();
      expect(component.authorForm.surname().getError('maxLength')).toBeDefined();
      edit({ email: 'jane@test.com', surname: 'Doe' });
      expect(component.authorForm().valid()).toBe(true);
    });

    it('should show the error messages only after submitting', async () => {
      await fixture.whenStable();
      expect(text()).not.toContain('Name is required');
      await submit(component.authorForm);
      await fixture.whenStable();
      expect(text()).toContain('Name is required');
    });

    it('should show the backend detail of a 409 on the form', async () => {
      edit({ isni: ISNI, name: 'Jane', surname: 'Doe', email: 'taken@test.com' });
      const saved = submit(component.authorForm);
      httpMock.expectOne('/api/admin/authors').flush(
        { status: 409, title: 'Conflict', detail: 'duplicate email', instance: '/api/admin/authors' },
        { status: 409, statusText: 'Conflict' });
      expect(await saved).toBe(false);
      await fixture.whenStable();
      expect(text()).toContain('The server rejected the data: duplicate email');
      expect(navigate).not.toHaveBeenCalled();
    });

    it('should show a generic message when the save fails for another reason', async () => {
      edit({ isni: ISNI, name: 'Jane', surname: 'Doe', email: 'jane@test.com' });
      const saved = submit(component.authorForm);
      httpMock.expectOne('/api/admin/authors').flush(null, { status: 500, statusText: 'Server Error' });
      expect(await saved).toBe(false);
      await fixture.whenStable();
      expect(text()).toContain(SAVE_FAILED_MESSAGE);
    });
  });

  describe('edit mode', () => {
    const author: Author = {
      isni: BOB, name: 'Bob', surname: 'Builder', email: 'bob@test.com',
      publications: [
        { isbn: 'isbn-1', title: 'Old copy', status: 'CONFIRMED' },
        { isbn: 'isbn-9', title: 'Ninth', description: 'd9', releaseDate: '02.01.2020', type: 'book', status: 'PENDING' }
      ]
    };

    it('should prefill the fields, keep unknown publications selectable and PUT without statuses', async () => {
      await setup(author);
      expect(component.isCreate()).toBe(false);
      expect(input('name').value).toBe('Bob');
      expect(input('surname').value).toBe('Builder');
      expect(input('isni').value).toBe(BOB);
      expect(input('isni').disabled).toBe(true);
      expect(component.model().publicationIsbns).toEqual(['isbn-1', 'isbn-9']);

      const saved = submit(component.authorForm);
      const req = httpMock.expectOne('/api/admin/authors');
      expect(req.request.method).toBe('PUT');
      expect(req.request.body).toEqual({
        isni: BOB, name: 'Bob', surname: 'Builder', email: 'bob@test.com', publications: [
          // the lookup's current details, else the author's own copy
          { isbn: 'isbn-1', title: 'First', description: 'd1', releaseDate: '01.07.2016', type: 'book' },
          { isbn: 'isbn-9', title: 'Ninth', description: 'd9', releaseDate: '02.01.2020', type: 'book' }
        ]
      });
      expect(component['publicationOptions']().find(option => option.isbn === 'isbn-9')?.label).toBe('Ninth');
      req.flush(author);
      await saved;
      expect(navigate).toHaveBeenCalledWith(['/', 'authors', BOB]);
    });

    it('should say when the publication list cannot be loaded', async () => {
      await setup(author, null);
      expect(text()).toContain('The publication list could not be loaded');
    });

    it('should show another author when the route data changes', async () => {
      await setup(author);
      fixture.componentRef.setInput('author', { ...author, isni: '0000000121000040', name: 'Zoe' });
      await fixture.whenStable();
      expect(input('name').value).toBe('Zoe');
    });
  });
});
