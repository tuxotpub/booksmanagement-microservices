import { Component, ChangeDetectionStrategy, InjectionToken, inject, input } from '@angular/core';
import { MatButtonModule } from '@angular/material/button';
import { MatIconModule } from '@angular/material/icon';

/** Reloads the page; a token so tests can spy on it. */
export const RELOAD_PAGE = new InjectionToken<() => void>('RELOAD_PAGE', {
  providedIn: 'root',
  factory: () => () => location.reload()
});

/** Shown below a micro-frontend's mount point when its remote could not be loaded. */
@Component({
  selector: 'app-remote-unavailable',
  imports: [MatButtonModule, MatIconModule],
  templateUrl: './remote-unavailable.html',
  changeDetection: ChangeDetectionStrategy.OnPush
})
export class RemoteUnavailable {

  private readonly reloadPage = inject(RELOAD_PAGE);

  /** Route data set by `remoteRoutes`. */
  readonly remoteName = input('');

  reload(): void {
    this.reloadPage();
  }
}
