const { defineConfig } = require('eslint/config');
const expoConfig = require('eslint-config-expo/flat');

module.exports = defineConfig([
  expoConfig,
  {
    files: ['jest.setup.js', '**/*.test.ts', '**/*.test.tsx', 'src/test/**'],
    languageOptions: { globals: { jest: 'readonly' } },
    // jest.mock factories are hoisted above imports, so they load modules with require().
    rules: { '@typescript-eslint/no-require-imports': 'off' },
  },
  {
    ignores: ['dist/*', '.expo/*', 'playwright-report/*', 'test-results/*'],
  },
]);
