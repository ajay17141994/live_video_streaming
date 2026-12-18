import {StyleSheet, Text, View} from 'react-native';
import {Button, Notice, Pill, Screen, Title} from '../components/Ui';
import type {SessionState} from '../session/model';
import {colors, space} from '../theme';

export function HostScreen({
  state,
  busy,
  onStart,
  onStop,
  onLeave,
  onOpenSettings,
  onClearError,
}: {
  state: SessionState;
  busy: boolean;
  onStart: () => void;
  onStop: () => void;
  onLeave: () => void;
  onOpenSettings: () => void;
  onClearError: () => void;
}) {
  const live = state.phase === 'host-live';
  const tone = state.peerName ? 'ok' : live ? 'wait' : 'wait';
  const label = state.peerName ? `${state.peerName} joined` : live ? 'Waiting for a guest' : 'Room is stopped';

  return (
    <Screen>
      <Title
        kicker="Host"
        title={live ? 'Room is open' : 'Open a room'}
        body="Keep this phone on the same Wi-Fi or start a hotspot. The other phone joins with the code below."
      />
      <Pill label={label} tone={tone} />
      {live ? (
        <View style={styles.card}>
          <Text style={styles.codeLabel}>Room code</Text>
          <Text style={styles.code}>{state.roomId}</Text>
          <Text style={styles.meta}>
            {state.ip}:{state.port || 9090}
          </Text>
          <Text style={styles.hint}>{state.detail || 'Share the code and the IP address.'}</Text>
        </View>
      ) : null}
      <View style={styles.grow} />
      {state.permissionMessage ? (
        <Notice message={state.permissionMessage} actionLabel="Open settings" onAction={onOpenSettings} />
      ) : null}
      {state.error ? (
        <Notice message={state.error} actionLabel="Dismiss" onAction={onClearError} />
      ) : null}
      <View style={styles.actions}>
        {live ? (
          <Button label="Stop room" kind="ghost" onPress={onStop} disabled={busy} />
        ) : (
          <Button label={busy ? 'Starting…' : 'Start room'} onPress={onStart} disabled={busy} />
        )}
        <Button label="Back" kind="ghost" onPress={onLeave} disabled={busy} />
      </View>
    </Screen>
  );
}

const styles = StyleSheet.create({
  card: {
    marginTop: space.lg,
    backgroundColor: colors.raised,
    borderRadius: 20,
    padding: space.lg,
    gap: space.xs,
    borderWidth: 1,
    borderColor: colors.line,
  },
  codeLabel: {color: colors.muted, letterSpacing: 1.2, textTransform: 'uppercase', fontSize: 12},
  code: {
    color: colors.lime,
    fontSize: 48,
    fontWeight: '700',
    letterSpacing: 6,
    fontVariant: ['tabular-nums'],
  },
  meta: {color: colors.text, fontSize: 18, marginTop: space.sm},
  hint: {color: colors.muted, fontSize: 14, lineHeight: 20, marginTop: space.sm},
  grow: {flex: 1},
  actions: {gap: space.sm, marginTop: space.md},
});
