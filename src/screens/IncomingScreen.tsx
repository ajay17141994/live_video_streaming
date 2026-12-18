import {StyleSheet, Text, View} from 'react-native';
import {Button, Notice, Screen} from '../components/Ui';
import type {SessionState} from '../session/model';
import {colors, space} from '../theme';

export function IncomingScreen({
  state,
  busy,
  onAccept,
  onReject,
  onOpenSettings,
}: {
  state: SessionState;
  busy: boolean;
  onAccept: () => void;
  onReject: () => void;
  onOpenSettings: () => void;
}) {
  return (
    <Screen>
      <View style={styles.center}>
        <Text style={styles.kicker}>Incoming call</Text>
        <Text style={styles.name}>{state.peerName || 'Guest'}</Text>
        <Text style={styles.body}>Wants to share video and audio in room {state.roomId}.</Text>
      </View>
      {state.permissionMessage ? (
        <Notice message={state.permissionMessage} actionLabel="Open settings" onAction={onOpenSettings} />
      ) : null}
      {state.error ? <Notice message={state.error} /> : null}
      <View style={styles.actions}>
        <Button label="Decline" kind="ghost" onPress={onReject} disabled={busy} />
        <Button label={busy ? 'Opening camera…' : 'Accept'} onPress={onAccept} disabled={busy} />
      </View>
    </Screen>
  );
}

const styles = StyleSheet.create({
  center: {flex: 1, justifyContent: 'center', gap: space.sm},
  kicker: {color: colors.lime, letterSpacing: 1.4, textTransform: 'uppercase'},
  name: {color: colors.text, fontSize: 42, fontWeight: '700'},
  body: {color: colors.muted, fontSize: 16, lineHeight: 22},
  actions: {gap: space.sm},
});
