import type {SessionEvent} from '../../specs/NativeLanCall';

export type Phase =
  | 'role'
  | 'host-idle'
  | 'host-live'
  | 'client-idle'
  | 'client-connecting'
  | 'client-live'
  | 'incoming'
  | 'outgoing'
  | 'in-call'
  | 'reconnecting';

export type DiscoveredHost = {
  name: string;
  ip: string;
  port: number;
  roomId: string;
};

export type SessionState = {
  phase: Phase;
  role: 'host' | 'client' | null;
  roomId: string;
  ip: string;
  port: number;
  peerName: string;
  detail: string;
  error: string | null;
  permissionMessage: string | null;
  discovered: DiscoveredHost[];
  micEnabled: boolean;
  cameraEnabled: boolean;
  usingFrontCamera: boolean;
  remoteReady: boolean;
  localReady: boolean;
  inBackground: boolean;
};

export type Action =
  | {source: 'native'; event: SessionEvent}
  | {source: 'ui'; type: 'choose-host' | 'choose-client' | 'back' | 'clear-error'}
  | {source: 'ui'; type: 'error'; message: string}
  | {source: 'ui'; type: 'permission'; message: string | null};

export const initialState: SessionState = {
  phase: 'role',
  role: null,
  roomId: '',
  ip: '',
  port: 0,
  peerName: '',
  detail: '',
  error: null,
  permissionMessage: null,
  discovered: [],
  micEnabled: true,
  cameraEnabled: true,
  usingFrontCamera: true,
  remoteReady: false,
  localReady: false,
  inBackground: false,
};

export function emptyEvent(overrides: Partial<SessionEvent> = {}): SessionEvent {
  return {
    type: 'snapshot',
    state: 'IDLE',
    role: 'none',
    roomId: '',
    ip: '',
    port: 0,
    deviceName: '',
    reason: '',
    micEnabled: true,
    cameraEnabled: true,
    usingFrontCamera: true,
    ...overrides,
  };
}
