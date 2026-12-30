import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';

import { Publication } from '../data/publication';
import { PublicationList } from './publication-list';

import { AuthSession, AuthUser, StaticSession } from '../../../shared';

/** The response of a list endpoint whose only page is `content`. */
const pageOf = <T>(content: T[]) => ({ content, page: 0, size: 20, totalElements: content.length, totalPages: 1 });

const LIBRARIAN: AuthUser = { name: 'Libby', librarian: true };
const ANN = '0000000121000016';
const BOB = '0000000121000024';

describe('PublicationList', () => {
  /** Who is signed in: a librarian unless a test says otherwise. */
  let user: AuthUser | null = LIBRARIAN;
  let component: PublicationList;
  let fixture: ComponentFixture<PublicationList>;
  let httpMock: HttpTestingController;

  const publications: Publication[] = [
    { isbn: 'i1', title: 'Ann', description: null, releaseDate: '01.07.2016', type: 'Book', authors: null },
    { isbn: 'i2', title: 'Bob', description: null, releaseDate: null, type: null, authors: [{ isni: ANN, name: 'Ann', surname: 'A', email: 'a@test.com', status: 'PENDING' }, { isni: BOB, name: 'Bob', surname: 'B', email: 'b@test.com', status: 'CONFIRMED' }, { isni: '0000000121000032', name: 'Cid', surname: 'C', email: 'c@test.com', status: 'REJECTED' }] },
    { isbn: 'i3', title: null, description: null, releaseDate: null, type: null, authors: [] }
  ];

  const element = () => fixture.nativeElement as HTMLElement;
  const rows = () => element().querySelectorAll('tr[mat-row]');

  async function create(): Promise<void> {
    TestBed.configureTestingModule({
      imports: [PublicationList],
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting(), { provide: AuthSession, useValue: new StaticSession(user) }]
    });
    httpMock = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(PublicationList);
    component = fixture.componentInstance;
    // The list is a resource: its request starts on the first change detection.
    fixture.detectChanges();
  }

  beforeEach(async () => {
    await create();
    httpMock.expectOne('/api/books?page=0&size=20').flush(pageOf(publications));
    await fixture.whenStable();
  });

  afterEach(() => {
    httpMock.verify();
    user = LIBRARIAN;
  });

  it('should render the publications by ISBN, with links to their pages', () => {
    expect(rows().length).toBe(3);
    expect(rows()[0].textContent).toContain('Ann');
    expect(rows()[1].textContent).toContain('Bob');
    expect(rows()[0].querySelector('a')?.getAttribute('href')).toBe('/publications/i1');
    expect(rows()[0].querySelector('a[aria-label=Edit]')?.getAttribute('href')).toBe('/publications/i1/edit');
  });

  it('should label a row without title by its ISBN, so it stays clickable', () => {
    expect(rows()[2].querySelector('a')?.textContent).toBe('Publication i3');
  });

  it('should show how many author links are pending or rejected', () => {
    expect(rows()[1].textContent).toContain('1 pending');
    expect(rows()[1].textContent).toContain('1 rejected');
    expect(rows()[0].textContent).not.toContain('pending');
    expect(rows()[0].textContent).not.toContain('rejected');
  });

  it('should link to the creation page', () => {
    expect(element().querySelector('a[href="/publications/new"]')).not.toBeNull();
  });

  it('deletePublication should delete then reload the list', async () => {
    component.deletePublication('i1');
    httpMock.expectOne('/api/admin/books/i1').flush(true);
    TestBed.tick();
    httpMock.expectOne('/api/books?page=0&size=20').flush(pageOf([publications[1]]));
    await fixture.whenStable();
    expect(rows().length).toBe(1);
  });

  it('should say when a delete fails and keep the list', async () => {
    component.deletePublication('i1');
    httpMock.expectOne('/api/admin/books/i1').flush(null, { status: 500, statusText: 'Server Error' });
    await fixture.whenStable();
    expect(element().textContent).toContain('Publication i1 could not be deleted.');
    expect(rows().length).toBe(3);
  });

  it('should say when the list cannot be loaded', async () => {
    TestBed.resetTestingModule();
    await create();
    httpMock.expectOne('/api/books?page=0&size=20').flush(null, { status: 500, statusText: 'Server Error' });
    await fixture.whenStable();
    expect(element().textContent).toContain('The publications could not be loaded.');
  });

  for (const [who, signedIn] of [['signed out', null], ['not a librarian', { name: 'Bob', librarian: false }]] as const) {
    it(`should offer nothing but reading when ${who}`, async () => {
      TestBed.resetTestingModule();
      user = signedIn;
      await create();
      httpMock.expectOne('/api/books?page=0&size=20').flush(pageOf(publications));
      await fixture.whenStable();
      expect(element().querySelector('a[href="/publications/new"], a[aria-label=Edit], button[aria-label=Delete]')).toBeNull();
    });
  }

  describe('with several pages', () => {
    const button = (label: string) => element().querySelector<HTMLButtonElement>(`button[aria-label="${label}"]`)!;

    beforeEach(async () => {
      TestBed.resetTestingModule();
      await create();
      httpMock.expectOne('/api/books?page=0&size=20').flush({ content: publications, page: 0, size: 20, totalElements: 21, totalPages: 2 });
      await fixture.whenStable();
      button('Next page').click();
      TestBed.tick();
    });

    it('should load the next page and show the current one meanwhile', async () => {
      expect(rows().length).toBe(3);
      expect(element().textContent).toContain('21 – 21 of 21');
      httpMock.expectOne('/api/books?page=1&size=20').flush({ content: [publications[1]], page: 1, size: 20, totalElements: 21, totalPages: 2 });
      await fixture.whenStable();
      expect(rows().length).toBe(1);
      expect(rows()[0].textContent).toContain('Bob');
      expect(button('Next page').getAttribute('aria-disabled')).toBe('true');
    });

    it('should go back a page when the last row of the last page is deleted', async () => {
      httpMock.expectOne('/api/books?page=1&size=20').flush({ content: [publications[0]], page: 1, size: 20, totalElements: 21, totalPages: 2 });
      await fixture.whenStable();
      component.deletePublication('i1');
      httpMock.expectOne('/api/admin/books/i1').flush(true);
      TestBed.tick();
      httpMock.expectOne('/api/books?page=1&size=20').flush({ content: [], page: 1, size: 20, totalElements: 20, totalPages: 1 });
      await vi.waitFor(() => {
        TestBed.tick();
        httpMock.expectOne('/api/books?page=0&size=20').flush({ content: publications, page: 0, size: 20, totalElements: 20, totalPages: 1 });
      });
      await fixture.whenStable();
      expect(rows().length).toBe(3);
    });

    it('should keep the paginator when a page cannot be loaded, to go back', async () => {
      httpMock.expectOne('/api/books?page=1&size=20').flush(null, { status: 500, statusText: 'Server Error' });
      await fixture.whenStable();
      expect(element().textContent).toContain('The publications could not be loaded.');
      expect(rows().length).toBe(0);
      button('Previous page').click();
      TestBed.tick();
      httpMock.expectOne('/api/books?page=0&size=20').flush({ content: publications, page: 0, size: 20, totalElements: 21, totalPages: 2 });
      await fixture.whenStable();
      expect(rows().length).toBe(3);
    });
  });
});
