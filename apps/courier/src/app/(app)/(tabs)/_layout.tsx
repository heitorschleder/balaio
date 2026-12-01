import { Tabs } from 'expo-router';
import { LogOut, PackageSearch, Truck, type LucideIcon } from 'lucide-react-native';
import { type ColorValue, Pressable, StyleSheet, Text } from 'react-native';
import { useSafeAreaInsets } from 'react-native-safe-area-context';

import { useSession } from '../../../session/SessionContext';
import { colors, space, text, weight } from '../../../theme';
import { Icon } from '../../../ui/Icon';

function SignOut() {
  const { signOut } = useSession();
  return (
    <Pressable accessibilityRole="button" onPress={() => void signOut()} style={styles.signOut} hitSlop={8}>
      <Icon icon={LogOut} size="sm" color={colors.accent} />
      <Text style={styles.signOutText}>Sign out</Text>
    </Pressable>
  );
}

/** The tab bar hands over its tint as a ColorValue; ours are always the plain strings set below. */
function TabIcon({ icon, color }: { icon: LucideIcon; color: ColorValue }) {
  return <Icon icon={icon} size="lg" color={typeof color === 'string' ? color : colors.textMuted} />;
}

/** Two lists. Each tab has an icon and its name in words; the icon never stands alone. */
export default function TabsLayout() {
  const { bottom } = useSafeAreaInsets();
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
        tabBarLabelStyle: { fontSize: text.xs, fontWeight: weight.semibold },
        tabBarLabelPosition: 'below-icon',
        // Icon above label needs more than the default bar; the inset keeps it clear of the home indicator.
        tabBarStyle: {
          backgroundColor: colors.surface,
          borderTopColor: colors.border,
          height: TAB_BAR_HEIGHT + bottom,
          paddingTop: space(1),
          paddingBottom: bottom + space(1),
        },
      }}
    >
      <Tabs.Screen
        name="index"
        options={{ title: 'Deliveries', tabBarIcon: ({ color }) => <TabIcon icon={Truck} color={color} /> }}
      />
      <Tabs.Screen
        name="available"
        options={{ title: 'Available', tabBarIcon: ({ color }) => <TabIcon icon={PackageSearch} color={color} /> }}
      />
    </Tabs>
  );
}

const TAB_BAR_HEIGHT = 60;

const styles = StyleSheet.create({
  signOut: { flexDirection: 'row', alignItems: 'center', gap: space(1), paddingHorizontal: space(4), paddingVertical: space(2) },
  signOutText: { color: colors.accent, fontSize: text.md, fontWeight: weight.medium },
});
