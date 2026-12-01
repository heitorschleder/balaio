/** @type {import('jest').Config} */
module.exports = {
  preset: 'jest-expo',
  testPathIgnorePatterns: ['/node_modules/', '/e2e/', '/demo/'],
  setupFiles: ['./jest.setup.js'],
  // Jest picks the package's "react-native" export, an ES module it does not transform; tests use the CommonJS build.
  moduleNameMapper: {
    '^lucide-react-native$': '<rootDir>/node_modules/lucide-react-native/dist/cjs/lucide-react-native.js',
  },
};
