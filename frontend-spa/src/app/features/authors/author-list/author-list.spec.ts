import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';

import { Author } from '../data/author';
import { AuthorList } from './author-list';

import { AuthSession, AuthUser, StaticSession } from '../../../shared';

/** The response of a list endpoint whose only page is `content`. */
const pageOf = <T>(content: T[]) => ({ content, page: 0, size: 20, totalElements: content.length, totalPages: 1 });

const LIBRARIAN: AuthUser = { name: 'Libby', librarian: true };
const ANN = '0000000121000016';
const BOB = '0000000121000024';
const NAMELESS = '0000000121000032';

describe('AuthorList', () => {
  /** Who is signed in: a librarian unless a test says otherwise. */
  let user: AuthUser | null = LIBRARIAN;
  let component: AuthorList;
  let fixture: ComponentFixture<AuthorList>;
  let httpMock: HttpTestingController;

  const authors: Author[] = [
    { isni: ANN, name: 'Ann', surname: 'A', email: 'ann@test.com', publications: null },
    { isni: BOB, name: 'Bob', surname: 'B', email: null, publications: [{ isbn: 'isbn-1', title: 'T1', status: 'PENDING' }, { isbn: 'isbn-2', title: 'T2', status: 'CONFIRMED' }, { isbn: 'isbn-3', title: 'T3', status: 'REJECTED' }] },
    { isni: NAMELESS, name: null, surname: null, email: null, publications: [] }
  ];

  const element = () => fixture.nativeElement as HTMLElement;
  const rows = () => element().querySelectorAll('tr[mat-row]');

  async function create(): Promise<void> {
    TestBed.configureTestingModule({
      imports: [AuthorList],
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting(), { provide: AuthSession, useValue: new StaticSession(user) }]
    });
    httpMock = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(AuthorList);
    component = fixture.componentInstance;
    // The list is a resource: its request starts on the first change detection.
    fixture.detectChanges();
  }

  beforeEach(async () => {
    await create();
    httpMock.expectOne('/api/authors?page=0&size=20').flush(pageOf(authors));
    await fixture.whenStable();
  });

  afterEach(() => {
    httpMock.verify();
    user = LIBRARIAN;
  });

  it('should render the authors by ISNI, with links to their pages', () => {
    expect(rows().length).toBe(3);
    expect(rows()[0].textContent).toContain('Ann');
    expect(rows()[1].textContent).toContain('Bob');
    expect(rows()[0].querySelector('a')?.getAttribute('href')).toBe(`/authors/${ANN}`);
    expect(rows()[0].querySelector('a[aria-label=Edit]')?.getAttribute('href')).toBe(`/authors/${ANN}/edit`);
    expect(rows()[0].textContent).toContain(ANN);
  });

  it('should label a row without name by its ISNI, so it stays clickable', () => {
    expect(rows()[2].querySelector('a')?.textContent).toBe(`Author ${NAMELESS}`);
  });

  it('should show how many publication links are pending or rejected', () => {
    expect(rows()[1].textContent).toContain('1 pending');
    expect(rows()[1].textContent).toContain('1 rejected');
    expect(rows()[0].textContent).not.toContain('pending');
    expect(rows()[0].textContent).not.toContain('rejected');
  });

  it('should link to the creation page', () => {
    expect(element().querySelector('a[href="/authors/new"]')).not.toBeNull();
  });

  it('deleteAuthor should delete then reload the list', async () => {
    component.deleteAuthor(ANN);
    httpMock.expectOne(`/api/admin/authors/${ANN}`).flush(true);
    TestBed.tick();
    httpMock.expectOne('/api/authors?page=0&size=20').flush(pageOf([authors[1]]));
    await fixture.whenStable();
    expect(rows().length).toBe(1);
  });

  it('should say when a delete fails and keep the list', async () => {
    component.deleteAuthor(ANN);
    httpMock.expectOne(`/api/admin/authors/${ANN}`).flush(null, { status: 500, statusText: 'Server Error' });
    await fixture.whenStable();
    expect(element().textContent).toContain(`Author ${ANN} could not be deleted.`);
    expect(rows().length).toBe(3);
  });

  it('should say when the list cannot be loaded', async () => {
    TestBed.resetTestingModule();
    await create();
    httpMock.expectOne('/api/authors?page=0&size=20').flush(null, { status: 500, statusText: 'Server Error' });
    await fixture.whenStable();
    expect(element().textContent).toContain('The authors could not be loaded.');
  });

  for (const [who, signedIn] of [['signed out', null], ['not a librarian', { name: 'Ann', librarian: false }]] as const) {
    it(`should offer no create, edit or delete when ${who}`, async () => {
      TestBed.resetTestingModule();
      user = signedIn;
      await create();
      httpMock.expectOne('/api/authors?page=0&size=20').flush(pageOf(authors));
      await fixture.whenStable();
      expect(rows().length).toBe(3);
      expect(element().querySelector('a[href="/authors/new"]')).toBeNull();
      expect(element().querySelector('a[aria-label=Edit], button[aria-label=Delete]')).toBeNull();
    });
  }

  describe('with several pages', () => {
    const button = (label: string) => element().querySelector<HTMLButtonElement>(`button[aria-label="${label}"]`)!;

    beforeEach(async () => {
      TestBed.resetTestingModule();
      await create();
      httpMock.expectOne('/api/authors?page=0&size=20').flush({ content: authors, page: 0, size: 20, totalElements: 21, totalPages: 2 });
      await fixture.whenStable();
      button('Next page').click();
      TestBed.tick();
    });

    it('should load the next page and show the current one meanwhile', async () => {
      expect(rows().length).toBe(3);
      expect(element().textContent).toContain('21 – 21 of 21');
      httpMock.expectOne('/api/authors?page=1&size=20').flush({ content: [authors[1]], page: 1, size: 20, totalElements: 21, totalPages: 2 });
      await fixture.whenStable();
      expect(rows().length).toBe(1);
      expect(rows()[0].textContent).toContain('Bob');
      expect(button('Next page').getAttribute('aria-disabled')).toBe('true');
    });

    it('should go back a page when the last row of the last page is deleted', async () => {
      httpMock.expectOne('/api/authors?page=1&size=20').flush({ content: [authors[0]], page: 1, size: 20, totalElements: 21, totalPages: 2 });
      await fixture.whenStable();
      component.deleteAuthor(ANN);
      httpMock.expectOne(`/api/admin/authors/${ANN}`).flush(true);
      TestBed.tick();
      httpMock.expectOne('/api/authors?page=1&size=20').flush({ content: [], page: 1, size: 20, totalElements: 20, totalPages: 1 });
      await vi.waitFor(() => {
        TestBed.tick();
        httpMock.expectOne('/api/authors?page=0&size=20').flush({ content: authors, page: 0, size: 20, totalElements: 20, totalPages: 1 });
      });
      await fixture.whenStable();
      expect(rows().length).toBe(3);
    });

    it('should keep the paginator when a page cannot be loaded, to go back', async () => {
      httpMock.expectOne('/api/authors?page=1&size=20').flush(null, { status: 500, statusText: 'Server Error' });
      await fixture.whenStable();
      expect(element().textContent).toContain('The authors could not be loaded.');
      expect(rows().length).toBe(0);
      button('Previous page').click();
      TestBed.tick();
      httpMock.expectOne('/api/authors?page=0&size=20').flush({ content: authors, page: 0, size: 20, totalElements: 21, totalPages: 2 });
      await fixture.whenStable();
      expect(rows().length).toBe(3);
    });
  });
});
