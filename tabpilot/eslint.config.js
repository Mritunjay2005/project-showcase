import js from '@eslint/js';
import { defineConfig, globalIgnores } from 'eslint/config';
import reactHooks from 'eslint-plugin-react-hooks';
import globals from 'globals';
import tseslint from 'typescript-eslint';

const NO_NETWORK_GLOBALS = [
  { name: 'fetch', message: 'TabPilot makes no network requests.' },
  { name: 'XMLHttpRequest', message: 'TabPilot makes no network requests.' },
  { name: 'WebSocket', message: 'TabPilot makes no network requests.' },
  { name: 'EventSource', message: 'TabPilot makes no network requests.' },
  { name: 'sendBeacon', message: 'TabPilot makes no network requests.' },
];

export default defineConfig([
  globalIgnores([
    'dist/**',
    'node_modules/**',
    'release/**',
    'store/**',
    'e2e/.artifacts/**',
    'coverage/**',
  ]),

  js.configs.recommended,
  ...tseslint.configs.recommended,

  // TypeScript + browser/extension source.
  {
    files: ['src/**/*.{ts,tsx}'],
    languageOptions: {
      ecmaVersion: 2022,
      sourceType: 'module',
      globals: {
        ...globals.browser,
        ...globals.webextensions,
      },
    },
    rules: {
      eqeqeq: ['error', 'always', { null: 'ignore' }],
      'no-console': ['warn', { allow: ['warn', 'error'] }],
      'no-eval': 'error',
      'no-implied-eval': 'error',
      'no-new-func': 'error',
      'no-script-url': 'error',
      'no-restricted-globals': ['error', ...NO_NETWORK_GLOBALS],
      '@typescript-eslint/no-unused-vars': [
        'error',
        { argsIgnorePattern: '^_', varsIgnorePattern: '^_', caughtErrorsIgnorePattern: '^_' },
      ],
    },
  },

  // React hooks rules apply to UI components only.
  {
    files: ['src/ui/**/*.{ts,tsx}'],
    plugins: { 'react-hooks': reactHooks },
    rules: {
      ...reactHooks.configs.flat.recommended.rules,
    },
  },

  // The MV3 service worker has no DOM: forbid `window`/`document` access and
  // keep it on worker globals only (plus the extension API).
  {
    files: ['src/background/**/*.ts'],
    languageOptions: {
      globals: {
        ...globals.serviceworker,
        ...globals.webextensions,
      },
    },
    rules: {
      'no-restricted-globals': [
        'error',
        { name: 'window', message: 'Service workers have no window global; use self.' },
        { name: 'document', message: 'Service workers have no document global.' },
        { name: 'localStorage', message: 'Use chrome.storage.local instead.' },
        { name: 'sessionStorage', message: 'Use chrome.storage.local instead.' },
        ...NO_NETWORK_GLOBALS,
      ],
    },
  },

  // Unit tests: Node + Vitest, with the fake chrome globals installed by tests.
  {
    files: ['tests/**/*.ts'],
    languageOptions: {
      globals: {
        ...globals.node,
        ...globals.webextensions,
      },
    },
    rules: {
      eqeqeq: ['error', 'always', { null: 'ignore' }],
      '@typescript-eslint/no-explicit-any': 'off',
      '@typescript-eslint/no-unused-vars': [
        'error',
        { argsIgnorePattern: '^_', varsIgnorePattern: '^_', caughtErrorsIgnorePattern: '^_' },
      ],
    },
  },

  // Plain Node.js tooling: build config, scripts, e2e and this config file.
  {
    files: ['*.{js,mjs,ts}', 'scripts/**/*.{js,mjs}', 'e2e/**/*.mjs'],
    languageOptions: {
      ecmaVersion: 2022,
      sourceType: 'module',
      globals: {
        ...globals.node,
        ...globals.browser,
        ...globals.webextensions,
      },
    },
    rules: {
      eqeqeq: ['error', 'always', { null: 'ignore' }],
      'no-console': 'off',
    },
  },
]);
