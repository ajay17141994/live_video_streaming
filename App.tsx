import {StatusBar, StyleSheet, View} from 'react-native';
import {SafeAreaProvider, useSafeAreaInsets} from 'react-native-safe-area-context';
import {CallScreen} from './src/screens/CallScreen';
import {ClientScreen} from './src/screens/ClientScreen';
import {HostScreen} from './src/screens/HostScreen';
import {IncomingScreen} from './src/screens/IncomingScreen';
import {RoleScreen} from './src/screens/RoleScreen';
import {useLanCall} from './src/session/useLanCall';
import {colors} from './src/theme';

function App() {
  return (
    <SafeAreaProvider>
      <StatusBar barStyle="light-content" />
      <Shell />
    </SafeAreaProvider>
  );
}

function Shell() {
  const insets = useSafeAreaInsets();
  const call = useLanCall();
  const {state} = call;
  const onCallSurface =
    state.phase === 'in-call' || state.phase === 'reconnecting' || state.phase === 'outgoing';

  return (
    <View style={[styles.root, {paddingTop: insets.top, paddingBottom: insets.bottom}]}>
      {state.phase === 'role' ? (
        <RoleScreen onHost={call.chooseHost} onClient={call.chooseClient} />
      ) : null}
      {state.phase === 'host-idle' || state.phase === 'host-live' ? (
        <HostScreen
          state={state}
          busy={call.busy}
          onStart={call.startHost}
          onStop={call.stopHost}
          onLeave={call.leave}
          onOpenSettings={call.openSettings}
          onClearError={call.clearError}
        />
      ) : null}
      {state.phase === 'client-idle' ||
      state.phase === 'client-connecting' ||
      state.phase === 'client-live' ? (
        <ClientScreen
          state={state}
          busy={call.busy}
          onConnect={call.connect}
          onCall={call.startCall}
          onDisconnect={call.disconnect}
          onLeave={call.leave}
          onOpenSettings={call.openSettings}
          onClearError={call.clearError}
        />
      ) : null}
      {state.phase === 'incoming' ? (
        <IncomingScreen
          state={state}
          busy={call.busy}
          onAccept={call.acceptCall}
          onReject={call.rejectCall}
          onOpenSettings={call.openSettings}
        />
      ) : null}
      {onCallSurface ? (
        <CallScreen
          state={state}
          busy={call.busy}
          onToggleMic={call.toggleMic}
          onToggleCamera={call.toggleCamera}
          onSwitchCamera={call.switchCamera}
          onEnd={call.endCall}
          onOpenSettings={call.openSettings}
        />
      ) : null}
    </View>
  );
}

const styles = StyleSheet.create({
  root: {
    flex: 1,
    backgroundColor: colors.bg,
  },
});

export default App;
