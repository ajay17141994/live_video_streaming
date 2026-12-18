import {StyleSheet, Text, View} from 'react-native';
import RtcVideoView from '../../specs/RtcVideoViewNativeComponent';
import {Button, Notice} from '../components/Ui';
import type {SessionState} from '../session/model';
import {colors, space} from '../theme';

export function CallScreen({
  state,
  busy,
  onToggleMic,
  onToggleCamera,
  onSwitchCamera,
  onEnd,
  onOpenSettings,
}: {
  state: SessionState;
  busy: boolean;
  onToggleMic: () => void;
  onToggleCamera: () => void;
  onSwitchCamera: () => void;
  onEnd: () => void;
  onOpenSettings: () => void;
}) {
  const status =
    state.phase === 'reconnecting'
      ? state.detail || 'Reconnecting'
      : state.phase === 'outgoing'
        ? 'Calling…'
        : state.remoteReady
          ? 'Live'
          : 'Connecting video';

  return (
    <View style={styles.root}>
      <View style={styles.stage}>
        <RtcVideoView style={styles.remote} stream="remote" mirror={false} />
        <View style={styles.pip}>
          <RtcVideoView
            style={styles.local}
            stream="local"
            mirror={state.usingFrontCamera}
          />
        </View>
        <View style={styles.status}>
          <Text style={styles.statusText}>{status}</Text>
          {state.inBackground ? <Text style={styles.statusText}>In background</Text> : null}
        </View>
      </View>
      <View style={styles.dock}>
        {state.permissionMessage ? (
          <Notice message={state.permissionMessage} actionLabel="Open settings" onAction={onOpenSettings} />
        ) : null}
        {state.error ? <Notice message={state.error} /> : null}
        <View style={styles.row}>
          <View style={styles.slot}>
            <Button
              label={state.micEnabled ? 'Mute' : 'Unmute'}
              kind="ghost"
              onPress={onToggleMic}
              disabled={busy || state.phase === 'outgoing'}
            />
          </View>
          <View style={styles.slot}>
            <Button
              label={state.cameraEnabled ? 'Camera off' : 'Camera on'}
              kind="ghost"
              onPress={onToggleCamera}
              disabled={busy || state.phase === 'outgoing'}
            />
          </View>
        </View>
        <View style={styles.row}>
          <View style={styles.slot}>
            <Button
              label="Flip"
              kind="ghost"
              onPress={onSwitchCamera}
              disabled={busy || !state.cameraEnabled || state.phase === 'outgoing'}
            />
          </View>
          <View style={styles.slot}>
            <Button label="End" kind="danger" onPress={onEnd} disabled={busy} />
          </View>
        </View>
      </View>
    </View>
  );
}

const styles = StyleSheet.create({
  root: {flex: 1, backgroundColor: colors.bg},
  stage: {flex: 1, marginHorizontal: space.md, borderRadius: 24, overflow: 'hidden', backgroundColor: '#000'},
  remote: {flex: 1},
  pip: {
    position: 'absolute',
    top: space.md,
    right: space.md,
    width: 112,
    height: 156,
    borderRadius: 16,
    overflow: 'hidden',
    borderWidth: 1,
    borderColor: colors.line,
  },
  local: {flex: 1},
  status: {
    position: 'absolute',
    left: space.md,
    bottom: space.md,
    gap: 4,
  },
  statusText: {color: colors.text, fontWeight: '700'},
  dock: {
    padding: space.md,
    gap: space.sm,
  },
  row: {flexDirection: 'row', gap: space.sm},
  slot: {flex: 1},
});
