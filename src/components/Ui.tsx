import type {ReactNode} from 'react';
import {Pressable, StyleSheet, Text, TextInput, View} from 'react-native';
import {colors, space} from '../theme';

export function Screen({children}: {children: ReactNode}) {
  return <View style={styles.screen}>{children}</View>;
}

export function Title({kicker, title, body}: {kicker?: string; title: string; body?: string}) {
  return (
    <View style={styles.titleBlock}>
      {kicker ? <Text style={styles.kicker}>{kicker}</Text> : null}
      <Text style={styles.title}>{title}</Text>
      {body ? <Text style={styles.body}>{body}</Text> : null}
    </View>
  );
}

export function Pill({label, tone}: {label: string; tone: 'ok' | 'wait' | 'bad'}) {
  return (
    <View
      style={[
        styles.pill,
        tone === 'ok' ? styles.pillOk : tone === 'bad' ? styles.pillBad : styles.pillWait,
      ]}>
      <Text style={styles.pillText}>{label}</Text>
    </View>
  );
}

export function Button({
  label,
  onPress,
  kind = 'primary',
  disabled = false,
}: {
  label: string;
  onPress: () => void;
  kind?: 'primary' | 'ghost' | 'danger';
  disabled?: boolean;
}) {
  return (
    <Pressable
      accessibilityRole="button"
      disabled={disabled}
      onPress={onPress}
      style={({pressed}) => [
        styles.button,
        kind === 'primary' && styles.primary,
        kind === 'ghost' && styles.ghost,
        kind === 'danger' && styles.danger,
        (pressed || disabled) && styles.pressed,
      ]}>
      <Text
        style={[
          styles.buttonText,
          kind === 'primary' ? styles.primaryText : styles.ghostText,
          kind === 'danger' && styles.dangerText,
        ]}>
        {label}
      </Text>
    </Pressable>
  );
}

export function Field({
  label,
  value,
  onChangeText,
  placeholder,
  autoCapitalize = 'none',
  keyboardType = 'default',
}: {
  label: string;
  value: string;
  onChangeText: (value: string) => void;
  placeholder: string;
  autoCapitalize?: 'none' | 'characters';
  keyboardType?: 'default' | 'numeric';
}) {
  return (
    <View style={styles.field}>
      <Text style={styles.fieldLabel}>{label}</Text>
      <TextInput
        value={value}
        onChangeText={onChangeText}
        placeholder={placeholder}
        placeholderTextColor={colors.muted}
        autoCapitalize={autoCapitalize}
        autoCorrect={false}
        keyboardType={keyboardType}
        style={styles.input}
      />
    </View>
  );
}

export function Notice({
  message,
  actionLabel,
  onAction,
}: {
  message: string;
  actionLabel?: string;
  onAction?: () => void;
}) {
  return (
    <View style={styles.notice}>
      <Text style={styles.noticeText}>{message}</Text>
      {actionLabel && onAction ? (
        <Pressable onPress={onAction} accessibilityRole="button">
          <Text style={styles.noticeAction}>{actionLabel}</Text>
        </Pressable>
      ) : null}
    </View>
  );
}

const styles = StyleSheet.create({
  screen: {
    flex: 1,
    paddingHorizontal: space.lg,
    paddingBottom: space.lg,
  },
  titleBlock: {
    gap: space.sm,
    marginBottom: space.lg,
  },
  kicker: {
    color: colors.lime,
    fontSize: 13,
    letterSpacing: 1.4,
    textTransform: 'uppercase',
  },
  title: {
    color: colors.text,
    fontSize: 34,
    lineHeight: 38,
    fontWeight: '700',
  },
  body: {
    color: colors.muted,
    fontSize: 16,
    lineHeight: 22,
  },
  pill: {
    alignSelf: 'flex-start',
    borderRadius: 999,
    paddingHorizontal: 12,
    paddingVertical: 6,
  },
  pillOk: {backgroundColor: '#243528'},
  pillWait: {backgroundColor: '#333018'},
  pillBad: {backgroundColor: colors.coralInk},
  pillText: {color: colors.text, fontSize: 13, fontWeight: '600'},
  button: {
    minHeight: 52,
    borderRadius: 16,
    alignItems: 'center',
    justifyContent: 'center',
    paddingHorizontal: space.md,
  },
  primary: {backgroundColor: colors.lime},
  ghost: {backgroundColor: colors.raised, borderWidth: 1, borderColor: colors.line},
  danger: {backgroundColor: colors.coral},
  pressed: {opacity: 0.72},
  buttonText: {fontSize: 16, fontWeight: '700'},
  primaryText: {color: colors.ink},
  ghostText: {color: colors.text},
  dangerText: {color: '#2a100c'},
  field: {gap: 6},
  fieldLabel: {color: colors.muted, fontSize: 13},
  input: {
    backgroundColor: colors.raised,
    borderColor: colors.line,
    borderWidth: 1,
    borderRadius: 14,
    color: colors.text,
    fontSize: 18,
    paddingHorizontal: 14,
    paddingVertical: 12,
  },
  notice: {
    backgroundColor: '#2a2618',
    borderRadius: 14,
    padding: space.md,
    gap: space.sm,
  },
  noticeText: {color: colors.text, fontSize: 14, lineHeight: 20},
  noticeAction: {color: colors.lime, fontWeight: '700'},
});
