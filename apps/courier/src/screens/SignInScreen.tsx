import { router } from 'expo-router';
import { KeyRound, LogIn } from 'lucide-react-native';
import { useState } from 'react';
import { KeyboardAvoidingView, Platform, ScrollView, StyleSheet, Text, TextInput, View } from 'react-native';
import { SafeAreaView } from 'react-native-safe-area-context';

import { SAMPLE_COURIER_KEY, SHIPPING_URL } from '../config';
import { messageFor } from '../session/messages';
import { KEY_FORMAT, useSession } from '../session/SessionContext';
import { colors, controlHeight, mono, radius, space, text, weight } from '../theme';
import { BalaioMark } from '../ui/BalaioMark';
import { Button } from '../ui/Button';
import { Icon, ICON_SIZE } from '../ui/Icon';
import { Notice } from '../ui/Notice';

export function SignInScreen() {
  const { signIn } = useSession();
  const [key, setKey] = useState('');
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  async function submit() {
    if (busy) return;
    const candidate = key.trim();
    if (!KEY_FORMAT.test(candidate)) {
      setError('Courier keys start with ck_test_ followed by 32 letters and digits.');
      return;
    }
    setBusy(true);
    setError(null);
    try {
      await signIn(candidate);
      router.replace('/');
    } catch (e) {
      setError(messageFor(e));
      setBusy(false);
    }
  }

  return (
    <SafeAreaView style={styles.safe}>
      <KeyboardAvoidingView behavior={Platform.OS === 'ios' ? 'padding' : undefined} style={styles.flex}>
        <ScrollView contentContainerStyle={styles.scroll} keyboardShouldPersistTaps="handled">
          <View style={styles.form}>
            <View style={styles.header}>
              <BalaioMark size={32} />
              <Text accessibilityRole="header" style={styles.title}>
                Balaio Courier
              </Text>
              <Text style={styles.sandbox}>Sandbox</Text>
            </View>
            <Text style={styles.lead}>Sign in with the courier key your operator gave you.</Text>

            <View style={styles.field}>
              <Text style={styles.label} nativeID="courier-key-label">
                Courier key
              </Text>
              <View style={styles.inputWrap}>
                <View style={styles.adornment} pointerEvents="none">
                  <Icon icon={KeyRound} color={colors.textMuted} />
                </View>
                <TextInput
                  accessibilityLabel="Courier key"
                  accessibilityLabelledBy="courier-key-label"
                  autoCapitalize="none"
                  autoComplete="off"
                  autoCorrect={false}
                  editable={!busy}
                  onChangeText={setKey}
                  onSubmitEditing={() => void submit()}
                  placeholder="ck_test_…"
                  placeholderTextColor={colors.textMuted}
                  returnKeyType="go"
                  spellCheck={false}
                  style={styles.input}
                  value={key}
                />
              </View>
            </View>

            {error && <Notice tone="error">{error}</Notice>}

            <Button
              label={busy ? 'Signing in…' : 'Sign in'}
              icon={LogIn}
              size="large"
              onPress={() => void submit()}
              disabled={busy}
            />

            <View style={styles.footnote}>
              <Text style={styles.muted}>Sandbox sample courier:</Text>
              <Text selectable style={[styles.muted, mono]}>
                {SAMPLE_COURIER_KEY}
              </Text>
              <Text style={styles.muted}>Shipping service: {SHIPPING_URL}</Text>
            </View>
          </View>
        </ScrollView>
      </KeyboardAvoidingView>
    </SafeAreaView>
  );
}

const styles = StyleSheet.create({
  safe: { flex: 1, backgroundColor: colors.bg },
  flex: { flex: 1 },
  scroll: { flexGrow: 1, justifyContent: 'center', padding: space(4) },
  form: { width: '100%', maxWidth: 420, alignSelf: 'center', gap: space(4) },
  header: { flexDirection: 'row', alignItems: 'center', gap: space(2) },
  title: { fontSize: text.xl, fontWeight: weight.semibold, color: colors.text },
  sandbox: {
    fontSize: text.xs,
    fontWeight: weight.medium,
    color: colors.warningFg,
    backgroundColor: colors.warningBg,
    paddingHorizontal: space(2),
    paddingVertical: 2,
    borderRadius: radius,
    overflow: 'hidden',
  },
  lead: { fontSize: text.md, color: colors.textMuted },
  field: { gap: space(1) },
  label: { fontSize: text.sm, fontWeight: weight.medium, color: colors.text },
  inputWrap: { justifyContent: 'center' },
  adornment: { position: 'absolute', left: space(3), zIndex: 1 },
  input: {
    minHeight: controlHeight,
    paddingLeft: space(3) + ICON_SIZE.md + space(2),
    borderWidth: 1,
    borderColor: colors.borderStrong,
    borderRadius: radius,
    backgroundColor: colors.surface,
    paddingHorizontal: space(3),
    fontSize: text.lg,
    color: colors.text,
  },
  footnote: { gap: space(1), paddingTop: space(2), borderTopWidth: 1, borderTopColor: colors.border },
  muted: { fontSize: text.sm, color: colors.textMuted },
});
