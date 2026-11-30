import { Tabs } from 'expo-router';
import { Pressable, StyleSheet, Text } from 'react-native';

import { useSession } from '../../../session/SessionContext';
import { colors, space, text, weight } from '../../../theme';

function SignOut() {
  const { signOut } = useSession();
  return (
    <Pressable accessibilityRole="button" onPress={() => void signOut()} style={styles.signOut} hitSlop={8}>
      <Text style={styles.signOutText}>Sign out</Text>
    </Pressable>
  );
}

/** Two lists, labelled in words: no icons to decode. */
export default function TabsLayout() {
  return (
    <Tabs
      screenOptions={{
        headerRight: () => <SignOut />,
        sceneStyle: { backgroundColor: colors.bg },
        headerTitleStyle: { color: colors.text, fontSize: text.lg, fontWeight: weight.semibold },
        headerStyle: { backgroundColor: colors.surface },
        headerShadowVisible: false,
        tabBarActiveTintColor: colors.accent,
        tabBarInactiveTintColor: colors.textMuted,
        tabBarIcon: () => null,
        tabBarIconStyle: { display: 'none' },
        tabBarLabelStyle: { fontSize: text.md, fontWeight: weight.semibold },
        tabBarLabelPosition: 'beside-icon',
        tabBarStyle: { backgroundColor: colors.surface, borderTopColor: colors.border },
      }}
    >
      <Tabs.Screen name="index" options={{ title: 'Deliveries' }} />
      <Tabs.Screen name="available" options={{ title: 'Available' }} />
    </Tabs>
  );
}

const styles = StyleSheet.create({
  signOut: { paddingHorizontal: space(4), paddingVertical: space(2) },
  signOutText: { color: colors.accent, fontSize: text.md, fontWeight: weight.medium },
});
