import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Router, provideRouter } from '@angular/router';
import { submit } from '@angular/forms/signals';
import { MockInstance } from 'vitest';

import { SAVE_FAILED_MESSAGE } from '../../../shared';
import { Publication } from '../data/publication';
import { blankPublication } from '../data/publication-resolver';
import { PublicationForm } from './publication-form';

import { AuthSession, AuthUser, StaticSession } from '../../../shared';

/** The response of a list endpoint whose only page is `content`. */
const pageOf = <T>(content: T[]) => ({ content, page: 0, size: 20, totalElements: content.length, totalPages: 1 });

const LIBRARIAN: AuthUser = { name: 'Libby', librarian: true };
const ANN = '0000000121000016';
const OTHER = '0000000121000999';

describe('PublicationForm', () => {
  /** Who is signed in: a librarian unless a test says otherwise. */
  let user: AuthUser | null = LIBRARIAN;
  let component: PublicationForm;
  let fixture: ComponentFixture<PublicationForm>;
  let httpMock: HttpTestingController;
  let navigate: MockInstance<Router['navigate']>;

  const element = () => fixture.nativeElement as HTMLElement;
  const text = () => element().textContent!;
  const input = (name: string) => element().querySelector<HTMLInputElement>(`[name="publication.${name}"]`)!;

  async function setup(publication: Publication, authors: object[] | null = [{ isni: ANN, name: 'Ann', surname: 'A', email: 'ann@test.com' }]): Promise<void> {
    TestBed.configureTestingModule({
      imports: [PublicationForm],
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting(), { provide: AuthSession, useValue: new StaticSession(user) }]
    });
    httpMock = TestBed.inject(HttpTestingController);
    navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    fixture = TestBed.createComponent(PublicationForm);
    component = fixture.componentInstance;
    // In the app the router binds the resolved `publication` route data to this input.
    fixture.componentRef.setInput('publication', publication);
    fixture.detectChanges();
    const lookup = httpMock.expectOne('/api/authors?page=0&size=100');
    if (authors === null) {
      lookup.flush(null, { status: 503, statusText: 'Unavailable' });
    } else {
      lookup.flush(pageOf(authors));
    }
    await fixture.whenStable();
  }

  function edit(changes: Partial<ReturnType<PublicationForm['model']>>): void {
    component.model.update(model => ({ ...model, ...changes }));
  }

  afterEach(() => {
    httpMock.verify();
    user = LIBRARIAN;
  });

  describe('create mode', () => {
    beforeEach(() => setup(blankPublication()));

    it('should start empty in create mode', () => {
      expect(component.isCreate()).toBe(true);
      expect(text()).toContain('New publication');
      expect(input('title').value).toBe('');
      expect(input('isbn').disabled).toBe(false);
    });

    it('saving should POST with the date as dd.MM.yyyy and blank fields as null, then show the publication', async () => {
      edit({ title: ' Book ', isbn: ' isbn6 ', releaseDate: '2024-03-15', authorIsnis: [ANN] });
      const saved = submit(component.publicationForm);
      const req = httpMock.expectOne('/api/admin/books');
      expect(req.request.method).toBe('POST');
      expect(req.request.body).toEqual({
        isbn: 'isbn6', title: 'Book', description: null, releaseDate: '15.03.2024', type: null, authors: [{ isni: ANN, name: 'Ann', surname: 'A', email: 'ann@test.com' }]
      });
      req.flush(req.request.body);
      expect(await saved).toBe(true);
      expect(navigate).toHaveBeenCalledWith(['/', 'publications', 'isbn6']);
    });

    it('should send no release date when it is empty', async () => {
      edit({ title: 'Book', isbn: 'isbn6' });
      const saved = submit(component.publicationForm);
      const req = httpMock.expectOne('/api/admin/books');
      expect(req.request.body.releaseDate).toBeNull();
      req.flush(req.request.body);
      await saved;
    });
  });

  describe('validation', () => {
    beforeEach(() => setup(blankPublication()));

    it('should not POST without an ISBN', async () => {
      edit({ title: 'Book' });
      expect(component.publicationForm.isbn().getError('required')).toBeDefined();
      expect(await submit(component.publicationForm)).toBe(false);
      edit({ isbn: '  ' });
      expect(await submit(component.publicationForm)).toBe(false);
      httpMock.expectNone('/api/admin/books');
    });

    it('should not POST without a title', async () => {
      edit({ isbn: 'isbn1' });
      expect(await submit(component.publicationForm)).toBe(false);
      edit({ title: '  ' });
      expect(await submit(component.publicationForm)).toBe(false);
      httpMock.expectNone('/api/admin/books');
      await fixture.whenStable();
      expect(text()).toContain('Title is required');
    });

    it('should reject fields longer than 255 characters', () => {
      edit({ title: 'Book', description: 'x'.repeat(256) });
      expect(component.publicationForm.description().getError('maxLength')).toBeDefined();
    });

    it('should show the backend detail of a 409 on the form', async () => {
      edit({ title: 'Book', isbn: 'isbn1' });
      const saved = submit(component.publicationForm);
      httpMock.expectOne('/api/admin/books').flush({ status: 409, title: 'Conflict', detail: 'duplicate isbn' },
        { status: 409, statusText: 'Conflict' });
      expect(await saved).toBe(false);
      await fixture.whenStable();
      expect(text()).toContain('The server rejected the data: duplicate isbn');
    });

    it('should show a generic message when the save fails for another reason', async () => {
      edit({ title: 'Book', isbn: 'isbn1' });
      const saved = submit(component.publicationForm);
      httpMock.expectOne('/api/admin/books').flush(null, { status: 502, statusText: 'Bad Gateway' });
      expect(await saved).toBe(false);
      await fixture.whenStable();
      expect(text()).toContain(SAVE_FAILED_MESSAGE);
    });
  });

  describe('edit mode', () => {
    const publication: Publication = {
      isbn: 'isbn3', title: 'Old', description: null, releaseDate: '01.02.2013', type: 'Book',
      authors: [
        { isni: ANN, name: 'Old', surname: 'Copy', email: 'old@test.com', status: 'CONFIRMED' },
        { isni: OTHER, name: 'Otto', surname: 'Other', email: 'otto@test.com', status: 'PENDING' }
      ]
    };

    it('should prefill the fields (date as yyyy-MM-dd) and PUT without statuses', async () => {
      await setup(publication);
      expect(component.isCreate()).toBe(false);
      expect(input('title').value).toBe('Old');
      expect(input('releaseDate').value).toBe('2013-02-01');
      expect(input('description').value).toBe('');
      expect(input('isbn').value).toBe('isbn3');
      expect(input('isbn').disabled).toBe(true);

      const saved = submit(component.publicationForm);
      const req = httpMock.expectOne('/api/admin/books');
      expect(req.request.method).toBe('PUT');
      expect(req.request.body).toEqual({
        isbn: 'isbn3', title: 'Old', description: null, releaseDate: '01.02.2013', type: 'Book',
        // the lookup's current details, else the publication's own copy
        authors: [
          { isni: ANN, name: 'Ann', surname: 'A', email: 'ann@test.com' },
          { isni: OTHER, name: 'Otto', surname: 'Other', email: 'otto@test.com' }
        ]
      });
      req.flush(publication);
      await saved;
      expect(navigate).toHaveBeenCalledWith(['/', 'publications', 'isbn3']);
    });

    it('should say when the author list cannot be loaded', async () => {
      await setup(publication, null);
      expect(text()).toContain('The author list could not be loaded');
    });
  });
});
