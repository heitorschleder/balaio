import { Text } from 'react-native';
import { act, fireEvent, render, screen, waitFor } from '@testing-library/react-native';

import { ApiError, NetworkError } from '../api/client';
import { memoryKeyStore } from '../session/keyStore';
import { useSession } from '../session/SessionContext';
import { fakeClient, KEY, withSession } from '../test/fakes';
import { router } from '../test/router';
import { SignInScreen } from './SignInScreen';

jest.mock('expo-router', () => require('../test/router').mockExpoRouter());

beforeEach(() => jest.clearAllMocks());

const signedOut = () => memoryKeyStore(null);

async function typeKeyAndSubmit(key: string) {
  await fireEvent.changeText(await screen.findByLabelText('Courier key'), key);
  await fireEvent.press(screen.getByRole('button', { name: 'Sign in' }));
}

describe('SignInScreen', () => {
  it('rejects a key that does not look like a courier key, without a request', async () => {
    const client = fakeClient();
    await render(withSession(<SignInScreen />, { client, keyStore: signedOut(), guard: false }));

    await typeKeyAndSubmit('sk_test_123');

    expect(await screen.findByText('Courier keys start with ck_test_ followed by 32 letters and digits.')).toBeTruthy();
    expect(client.mine).not.toHaveBeenCalled();
  });

  it('shows the not-recognised message on 401', async () => {
    const client = fakeClient({ mine: jest.fn().mockRejectedValue(new ApiError(401, 'unauthenticated', 'x')) });
    await render(withSession(<SignInScreen />, { client, keyStore: signedOut(), guard: false }));

    await typeKeyAndSubmit(KEY);

    expect(await screen.findByText('This courier key was not recognised.')).toBeTruthy();
    expect(router.replace).not.toHaveBeenCalled();
  });

  it('shows the connection message when the service is unreachable', async () => {
    const client = fakeClient({ mine: jest.fn().mockRejectedValue(new NetworkError(new TypeError('x'))) });
    await render(withSession(<SignInScreen />, { client, keyStore: signedOut(), guard: false }));

    await typeKeyAndSubmit(KEY);

    expect(await screen.findByText(/Can't reach the shipping service/)).toBeTruthy();
  });

  it('signs in, stores the key and opens the deliveries', async () => {
    const keyStore = signedOut();
    const client = fakeClient();
    await render(withSession(<SignInScreen />, { client, keyStore, guard: false }));

    await typeKeyAndSubmit(`  ${KEY} `);

    await waitFor(() => expect(router.replace).toHaveBeenCalledWith('/'));
    expect(await keyStore.load()).toBe(KEY);
  });

  it('sends one request for a double press', async () => {
    let answer: () => void = () => {};
    const client = fakeClient({ mine: jest.fn(() => new Promise<never[]>((r) => (answer = () => r([])))) });
    await render(withSession(<SignInScreen />, { client, keyStore: signedOut(), guard: false }));

    await typeKeyAndSubmit(KEY);
    await fireEvent.press(screen.getByRole('button', { name: 'Signing in…' }));
    await act(async () => answer());

    expect(client.mine).toHaveBeenCalledTimes(1);
  });
});

describe('session', () => {
  function Probe({ error }: { error: unknown }) {
    const session = useSession();
    return (
      <>
        <SessionStatus status={session.status} />
        <PressToFail onPress={() => session.handleError(error)} />
      </>
    );
  }

  it('a 401 from any call signs out and deletes the key', async () => {
    const keyStore = memoryKeyStore(KEY);
    await render(withSession(<Probe error={new ApiError(401, 'unauthenticated', 'x')} />, { keyStore, guard: false }));
    expect(await screen.findByText('signedIn')).toBeTruthy();

    await fireEvent.press(screen.getByText('fail'));

    expect(await screen.findByText('signedOut')).toBeTruthy();
    expect(await keyStore.load()).toBeNull();
  });

  it('other errors keep the session', async () => {
    await render(withSession(<Probe error={new NetworkError(new TypeError('x'))} />, { guard: false }));
    expect(await screen.findByText('signedIn')).toBeTruthy();

    await fireEvent.press(screen.getByText('fail'));

    expect(screen.getByText('signedIn')).toBeTruthy();
  });
});

const SessionStatus = ({ status }: { status: string }) => <Text>{status}</Text>;
const PressToFail = ({ onPress }: { onPress: () => void }) => <Text onPress={onPress}>fail</Text>;
