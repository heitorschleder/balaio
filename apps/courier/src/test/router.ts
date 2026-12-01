/** A stand-in for expo-router's imperative router; `jest.mock('expo-router', () => mockExpoRouter())`. */
export const router = { push: jest.fn(), navigate: jest.fn(), replace: jest.fn(), back: jest.fn(), canGoBack: jest.fn(() => true) };

export function mockExpoRouter() {
  const React = require('react');
  return {
    router,
    useRouter: () => router,
    useLocalSearchParams: jest.fn(() => ({})),
    useFocusEffect: (effect: () => void | (() => void)) => React.useEffect(effect, [effect]),
    Redirect: () => null,
    Stack: { Screen: () => null },
  };
}
