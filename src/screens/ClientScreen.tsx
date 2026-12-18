import {useState} from 'react';
import {Pressable, ScrollView, StyleSheet, Text, View} from 'react-native';
import {Button, Field, Notice, Pill, Screen, Title} from '../components/Ui';
import type {DiscoveredHost, SessionState} from '../session/model';
import {colors, space} from '../theme';

export function ClientScreen({
  state,
  busy,
  onConnect,
  onCall,
  onDisconnect,
  onLeave,
  onOpenSettings,
  onClearError,
}: {
  state: SessionState;
  busy: boolean;
  onConnect: (ip: string, port: string, roomId: string) => void;
  onCall: () => void;
  onDisconnect: () => void;
  onLeave: () => void;
  onOpenSettings: () => void;
  onClearError: () => void;
}) {
  const [ip, setIp] = useState(state.ip);
  const [port, setPort] = useState(state.port ? String(state.port) : '9090');
  const [roomId, setRoomId] = useState(state.roomId);
  const joined = state.phase === 'client-live';
  const connecting = state.phase === 'client-connecting';

  function useHost(host: DiscoveredHost) {
    setIp(host.ip);
    setPort(String(host.port));
    setRoomId(host.roomId);
    onConnect(host.ip, String(host.port), host.roomId);
  }

  return (
    <Screen>
      <ScrollView contentContainerStyle={styles.scroll} keyboardShouldPersistTaps="handled">
        <Title
          kicker="Guest"
          title={joined ? 'You are in the room' : 'Find the host'}
          body="Scan this Wi-Fi, or type the IP address and room code shown on the host phone."
        />
        <Pill
          label={joined ? `Connected to ${state.peerName || 'host'}` : connecting ? 'Connecting' : 'Not connected'}
          tone={joined ? 'ok' : 'wait'}
        />
        {state.discovered.length > 0 ? (
          <View style={styles.list}>
            {state.discovered.map(host => (
              <Pressable
                key={`${host.ip}:${host.port}`}
                style={styles.host}
                onPress={() => useHost(host)}
                accessibilityRole="button">
                <Text style={styles.hostName}>{host.name}</Text>
                <Text style={styles.hostMeta}>
                  {host.roomId} · {host.ip}:{host.port}
                </Text>
              </Pressable>
            ))}
          </View>
        ) : (
          <Text style={styles.search}>Searching this Wi-Fi for a LanCall host…</Text>
        )}
        <Field label="Host IP" value={ip} onChangeText={setIp} placeholder="192.168.1.20" />
        <Field label="Port" value={port} onChangeText={setPort} placeholder="9090" keyboardType="numeric" />
        <Field
          label="Room code"
          value={roomId}
          onChangeText={value => setRoomId(value.toUpperCase())}
          placeholder="AB12CD"
          autoCapitalize="characters"
        />
        {state.detail ? <Text style={styles.search}>{state.detail}</Text> : null}
        {state.permissionMessage ? (
          <Notice message={state.permissionMessage} actionLabel="Open settings" onAction={onOpenSettings} />
        ) : null}
        {state.error ? <Notice message={state.error} actionLabel="Dismiss" onAction={onClearError} /> : null}
      </ScrollView>
      <View style={styles.actions}>
        {joined ? (
          <Button label={busy ? 'Calling…' : 'Start video call'} onPress={onCall} disabled={busy} />
        ) : (
          <Button
            label={connecting ? 'Connecting…' : 'Connect'}
            onPress={() => onConnect(ip, port, roomId)}
            disabled={busy || connecting}
          />
        )}
        {joined ? <Button label="Leave room" kind="ghost" onPress={onDisconnect} disabled={busy} /> : null}
        <Button label="Back" kind="ghost" onPress={onLeave} disabled={busy} />
      </View>
    </Screen>
  );
}

const styles = StyleSheet.create({
  scroll: {gap: space.md, paddingBottom: space.md},
  list: {gap: space.sm},
  host: {
    backgroundColor: colors.raised,
    borderRadius: 14,
    padding: space.md,
    borderWidth: 1,
    borderColor: colors.line,
  },
  hostName: {color: colors.text, fontSize: 16, fontWeight: '700'},
  hostMeta: {color: colors.muted, marginTop: 4},
  search: {color: colors.muted, fontSize: 14, lineHeight: 20},
  actions: {gap: space.sm},
});
