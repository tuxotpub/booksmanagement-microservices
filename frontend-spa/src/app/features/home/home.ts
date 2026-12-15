import { Component, ChangeDetectionStrategy } from '@angular/core';
import { RouterLink } from '@angular/router';
import { MatButtonModule } from '@angular/material/button';
import { MatCardModule } from '@angular/material/card';

import { AUTHORS_ROUTE, PUBLICATIONS_ROUTE } from '../../shared';

/** Landing page. */
@Component({
  selector: 'app-home',
  imports: [RouterLink, MatButtonModule, MatCardModule],
  templateUrl: './home.html',
  styleUrl: './home.css',
  changeDetection: ChangeDetectionStrategy.OnPush
})
export class Home {
  protected readonly authorsLink = ['/', AUTHORS_ROUTE];
  protected readonly publicationsLink = ['/', PUBLICATIONS_ROUTE];
}
