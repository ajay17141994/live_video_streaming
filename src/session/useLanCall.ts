import {useCallback, useEffect, useReducer, useState} from 'react';
import {Linking} from 'react-native';
import NativeLanCall from '../../specs/NativeLanCall';
import {
  ensureCallPermissions,
  ensureDiscoveryPermission,
  ensureNotifications,
} from '../permissions';
import {type SessionState, initialState} from './model';
import {reduceSession} from './reducer';

function errorMessage(error: unknown): string {
  if (error && typeof error === 'object' && 'message' in error) {
    const message = (error as {message?: unknown}).message;
    if (typeof message === 'string' && message.length > 0) {
      return message;
    }
  }
  return 'Something went wrong on the local network';
}

export function useLanCall() {
  const [state, dispatch] = useReducer(reduceSession, initialState);
  const [busy, setBusy] = useState(false);

  useEffect(() => {
    const subscription = NativeLanCall.onSessionEvent(event => {
      dispatch({source: 'native', event});
    });
    NativeLanCall.getSnapshot()
      .then(event => dispatch({source: 'native', event: {...event, type: 'snapshot'}}))
      .catch(() => undefined);
    return () => subscription.remove();
  }, []);

  const run = useCallback(async (task: () => Promise<unknown>) => {
    setBusy(true);
    try {
      await task();
    } catch (error) {
      dispatch({source: 'ui', type: 'error', message: errorMessage(error)});
    } finally {
      setBusy(false);
    }
  }, []);

  const chooseHost = useCallback(() => {
    dispatch({source: 'ui', type: 'choose-host'});
  }, []);

  const chooseClient = useCallback(() => {
    dispatch({source: 'ui', type: 'choose-client'});
    run(async () => {
      const allowed = await ensureDiscoveryPermission();
      if (!allowed) {
        dispatch({
          source: 'ui',
          type: 'permission',
          message: 'Allow nearby devices so LanCall can find a host on this Wi-Fi.',
        });
        return;
      }
      await NativeLanCall.startDiscovery();
    });
  }, [run]);

  const startHost = useCallback(() => {
    run(async () => {
      const notified = await ensureNotifications();
      if (!notified) {
        dispatch({
          source: 'ui',
          type: 'permission',
          message:
            'Notifications stay off. The room still starts, but Android may close it in the background.',
        });
      }
      await NativeLanCall.startLocalServer();
    });
  }, [run]);

  const stopHost = useCallback(() => {
    run(() => NativeLanCall.stopLocalServer());
  }, [run]);

  const connect = useCallback(
    (ip: string, port: string, roomId: string) => {
      run(() => NativeLanCall.connectToHost(ip.trim(), Number(port) || 9090, roomId.trim()));
    },
    [run],
  );

  const disconnect = useCallback(() => {
    run(async () => {
      await NativeLanCall.stopDiscovery();
      await NativeLanCall.disconnect();
    });
  }, [run]);

  const startCall = useCallback(() => {
    run(async () => {
      const allowed = await ensureCallPermissions();
      if (!allowed) {
        dispatch({
          source: 'ui',
          type: 'permission',
          message: 'Camera and microphone access are required before a call.',
        });
        return;
      }
      await ensureNotifications();
      await NativeLanCall.startVideoCall();
    });
  }, [run]);

  const acceptCall = useCallback(() => {
    run(async () => {
      const allowed = await ensureCallPermissions();
      if (!allowed) {
        dispatch({
          source: 'ui',
          type: 'permission',
          message: 'Camera and microphone access are required to answer.',
        });
        return;
      }
      await ensureNotifications();
      await NativeLanCall.acceptCall();
    });
  }, [run]);

  const rejectCall = useCallback(() => {
    run(() => NativeLanCall.rejectCall());
  }, [run]);

  const endCall = useCallback(() => {
    run(() => NativeLanCall.endCall());
  }, [run]);

  const toggleMic = useCallback(() => {
    run(() => NativeLanCall.toggleMicrophone(!state.micEnabled));
  }, [run, state.micEnabled]);

  const toggleCamera = useCallback(() => {
    run(() => NativeLanCall.toggleCamera(!state.cameraEnabled));
  }, [run, state.cameraEnabled]);

  const switchCamera = useCallback(() => {
    run(() => NativeLanCall.switchCamera());
  }, [run]);

  const leave = useCallback(() => {
    const phase = state.phase;
    const role = state.role;
    dispatch({source: 'ui', type: 'back'});
    run(async () => {
      if (phase === 'in-call' || phase === 'outgoing' || phase === 'reconnecting' || phase === 'incoming') {
        try {
          await NativeLanCall.endCall();
        } catch {
          // The engine may already have released the call.
        }
      }
      if (role === 'host') {
        await NativeLanCall.stopLocalServer();
      } else {
        await NativeLanCall.stopDiscovery();
        await NativeLanCall.disconnect();
      }
    });
  }, [run, state.phase, state.role]);

  const openSettings = useCallback(() => {
    Linking.openSettings().catch(() => undefined);
  }, []);

  const clearError = useCallback(() => {
    dispatch({source: 'ui', type: 'clear-error'});
  }, []);

  return {
    state: state as SessionState,
    busy,
    chooseHost,
    chooseClient,
    startHost,
    stopHost,
    connect,
    disconnect,
    startCall,
    acceptCall,
    rejectCall,
    endCall,
    toggleMic,
    toggleCamera,
    switchCamera,
    leave,
    openSettings,
    clearError,
  };
}
