import { Component, ChangeDetectionStrategy, inject } from '@angular/core';
import { RouterLink, RouterLinkActive } from '@angular/router';
import { MatButtonModule } from '@angular/material/button';
import { MatIconModule } from '@angular/material/icon';
import { MatToolbarModule } from '@angular/material/toolbar';

import { AUTHORS_ROUTE, AuthSession, PUBLICATIONS_ROUTE } from '../../../shared';

/** Toolbar with the navigation between the features, and sign-in / sign-out. */
@Component({
  selector: 'app-header',
  imports: [RouterLink, RouterLinkActive, MatButtonModule, MatIconModule, MatToolbarModule],
  templateUrl: './header.html',
  styleUrl: './header.css',
  changeDetection: ChangeDetectionStrategy.OnPush
})
export class Header {

  private readonly session = inject(AuthSession);

  protected readonly authorsLink = ['/', AUTHORS_ROUTE];
  protected readonly publicationsLink = ['/', PUBLICATIONS_ROUTE];

  protected readonly user = this.session.user;

  login(): void {
    this.session.login();
  }

  logout(): void {
    this.session.logout();
  }
}
