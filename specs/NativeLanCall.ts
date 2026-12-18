import type {CodegenTypes, TurboModule} from 'react-native';
import {TurboModuleRegistry} from 'react-native';

/**
 * Snapshot pushed from the Kotlin engine. Every field is always present so
 * the native emitter and the UI reducer stay in lockstep.
 */
export type SessionEvent = {
  type: string;
  state: string;
  role: string;
  roomId: string;
  ip: string;
  port: number;
  deviceName: string;
  reason: string;
  micEnabled: boolean;
  cameraEnabled: boolean;
  usingFrontCamera: boolean;
};

export interface Spec extends TurboModule {
  startLocalServer(): Promise<SessionEvent>;
  stopLocalServer(): Promise<void>;
  connectToHost(ip: string, port: number, roomId: string): Promise<void>;
  disconnect(): Promise<void>;
  startDiscovery(): Promise<void>;
  stopDiscovery(): Promise<void>;
  startVideoCall(): Promise<void>;
  acceptCall(): Promise<void>;
  rejectCall(): Promise<void>;
  switchCamera(): Promise<boolean>;
  toggleMicrophone(enabled: boolean): Promise<boolean>;
  toggleCamera(enabled: boolean): Promise<boolean>;
  endCall(): Promise<void>;
  getSnapshot(): Promise<SessionEvent>;
  readonly onSessionEvent: CodegenTypes.EventEmitter<SessionEvent>;
}

export default TurboModuleRegistry.getEnforcing<Spec>('NativeLanCall');
