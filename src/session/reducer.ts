import type {SessionEvent} from '../../specs/NativeLanCall';
import {
  type Action,
  type Phase,
  type SessionState,
  initialState,
} from './model';

function withMedia(state: SessionState, event: SessionEvent): SessionState {
  return {
    ...state,
    micEnabled: event.micEnabled,
    cameraEnabled: event.cameraEnabled,
    usingFrontCamera: event.usingFrontCamera,
  };
}

function withIdentity(state: SessionState, event: SessionEvent): SessionState {
  return {
    ...withMedia(state, event),
    roomId: event.roomId || state.roomId,
    ip: event.ip || state.ip,
    port: event.port || state.port,
    peerName: event.deviceName || state.peerName,
    detail: event.reason || state.detail,
  };
}

function phaseFromEngine(event: SessionEvent, fallback: Phase): Phase {
  switch (event.state) {
    case 'HOSTING':
      return 'host-live';
    case 'JOINED':
      return event.role === 'client' ? 'client-live' : 'host-live';
    case 'CLIENT_CONNECTING':
      return 'client-connecting';
    case 'INCOMING':
      return 'incoming';
    case 'OUTGOING':
      return 'outgoing';
    case 'IN_CALL':
      return 'in-call';
    case 'RECONNECTING':
      return 'reconnecting';
    default:
      return fallback;
  }
}

function restore(state: SessionState, event: SessionEvent): SessionState {
  if (!event.role || event.role === 'none' || event.state === 'IDLE') {
    return state;
  }
  return {
    ...withIdentity(state, event),
    role: event.role === 'client' ? 'client' : 'host',
    phase: phaseFromEngine(event, state.phase),
    error: null,
  };
}

export function reduceSession(state: SessionState, action: Action): SessionState {
  if (action.source === 'ui') {
    switch (action.type) {
      case 'choose-host':
        return {...initialState, phase: 'host-idle', role: 'host'};
      case 'choose-client':
        return {...initialState, phase: 'client-idle', role: 'client'};
      case 'back':
        return initialState;
      case 'clear-error':
        return {...state, error: null, permissionMessage: null};
      case 'error':
        return {...state, error: action.message};
      case 'permission':
        return {...state, permissionMessage: action.message};
      default:
        return state;
    }
  }

  const event = action.event;
  if (state.phase === 'role' && event.type !== 'snapshot') {
    return state;
  }

  const base = withIdentity(state, event);

  switch (event.type) {
    case 'server-started':
      return {
        ...base,
        phase: 'host-live',
        role: 'host',
        error: null,
        permissionMessage: null,
      };
    case 'server-stopped':
      return {
        ...initialState,
        phase: 'host-idle',
        role: 'host',
        detail: event.reason,
      };
    case 'host-found': {
      if (!event.ip) {
        return state;
      }
      const host = {
        name: event.deviceName || `${event.ip}:${event.port}`,
        ip: event.ip,
        port: event.port,
        roomId: event.roomId,
      };
      const discovered = state.discovered.filter(
        item => item.ip !== host.ip || item.port !== host.port,
      );
      return {...base, discovered: [...discovered, host], peerName: state.peerName};
    }
    case 'host-lost':
      return {
        ...base,
        discovered: state.discovered.filter(item => item.name !== event.deviceName),
        peerName: state.peerName,
      };
    case 'peer-joined':
      return {
        ...base,
        role: event.role === 'client' ? 'client' : 'host',
        phase: event.role === 'client' ? 'client-live' : 'host-live',
        error: null,
      };
    case 'peer-left':
      return {
        ...base,
        phase: event.role === 'client' ? 'client-idle' : 'host-live',
        peerName: '',
        remoteReady: false,
        localReady: false,
      };
    case 'incoming-call':
      return {...base, phase: 'incoming', role: 'host'};
    case 'outgoing-call':
      return {...base, phase: 'outgoing', role: 'client', remoteReady: false};
    case 'call-accepted':
    case 'reconnected':
      return {...base, phase: 'in-call', error: null};
    case 'remote-video':
      return {...base, phase: 'in-call', remoteReady: true, error: null};
    case 'local-video':
      return {...base, localReady: true};
    case 'call-rejected':
      return {
        ...base,
        phase: 'client-live',
        remoteReady: false,
        localReady: false,
        error: event.reason || 'Call declined',
      };
    case 'call-ended':
      return {
        ...base,
        phase: phaseFromEngine(
          event,
          state.role === 'host' ? 'host-live' : 'client-idle',
        ),
        remoteReady: false,
        localReady: false,
        peerName: event.state === 'JOINED' ? base.peerName : '',
      };
    case 'reconnecting':
      if (
        state.phase === 'in-call' ||
        state.phase === 'outgoing' ||
        state.phase === 'reconnecting' ||
        state.localReady ||
        state.remoteReady
      ) {
        return {...base, phase: 'reconnecting'};
      }
      return {...base, phase: 'client-connecting'};
    case 'connection-failed':
      return {
        ...base,
        phase: state.role === 'host' ? 'host-live' : 'client-idle',
        error: event.reason || 'Connection failed',
        remoteReady: false,
        localReady: false,
      };
    case 'connection-state':
      if (event.state === 'CLIENT_CONNECTING') {
        return {...base, phase: 'client-connecting', role: 'client'};
      }
      return base;
    case 'error':
      return {...base, error: event.reason || 'Something went wrong'};
    case 'permission-required':
      return {
        ...base,
        permissionMessage: event.reason || 'Permission required',
        detail: state.detail,
      };
    case 'lifecycle':
      return {
        ...base,
        inBackground: event.reason === 'background',
        detail: state.detail,
        peerName: state.peerName,
      };
    case 'media-updated':
      return {...base, peerName: state.peerName};
    case 'snapshot':
      return restore(state, event);
    default:
      return base;
  }
}
