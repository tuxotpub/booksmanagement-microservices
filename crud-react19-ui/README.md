# crud-react19-ui

React port of `crud-angular16-ui`: React 19, Vite, TypeScript, React Router, Material UI and Bootstrap CSS.

| Command | Purpose |
| --- | --- |
| `npm install` | Install dependencies |
| `npm start` | Dev server on http://localhost:4200 |
| `npm run build` | Type-check and build to `dist/` |
| `npm test` | Run the unit tests |

The app calls the `crud-spring3-services` backend at `http://localhost:9090` (see `src/employee.service.ts`).
That backend only allows CORS requests from `http://localhost:4200`, so this app and the Angular UIs
use the same port and cannot run at the same time.

Docker: `docker build -t crud-react19-ui . && docker run --rm -p 4200:80 crud-react19-ui`
