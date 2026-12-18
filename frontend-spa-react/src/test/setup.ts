import '@testing-library/jest-dom/vitest';
import { configure } from '@testing-library/react';

// The pages are lazy chunks with MUI inside: their first import in jsdom can take longer than the default 1 s,
// especially with the test files running in parallel.
configure({ asyncUtilTimeout: 5000 });
