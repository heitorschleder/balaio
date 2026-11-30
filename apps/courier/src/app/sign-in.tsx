import { Redirect } from 'expo-router';

import { SignInScreen } from '../screens/SignInScreen';
import { useSession } from '../session/SessionContext';

export default function SignInRoute() {
  const { status } = useSession();
  if (status === 'signedIn') {
    return <Redirect href="/" />;
  }
  return <SignInScreen />;
}
