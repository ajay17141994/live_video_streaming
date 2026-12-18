/**
 * @format
 */

import React from 'react';
import ReactTestRenderer from 'react-test-renderer';
import App from '../App';

jest.mock('../specs/NativeLanCall', () => ({
  __esModule: true,
  default: {
    onSessionEvent: () => ({remove: jest.fn()}),
    getSnapshot: jest.fn().mockResolvedValue({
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
    }),
    startLocalServer: jest.fn(),
    stopLocalServer: jest.fn(),
    connectToHost: jest.fn(),
    disconnect: jest.fn(),
    startDiscovery: jest.fn(),
    stopDiscovery: jest.fn(),
    startVideoCall: jest.fn(),
    acceptCall: jest.fn(),
    rejectCall: jest.fn(),
    switchCamera: jest.fn(),
    toggleMicrophone: jest.fn(),
    toggleCamera: jest.fn(),
    endCall: jest.fn(),
  },
}));

jest.mock('../specs/RtcVideoViewNativeComponent', () => 'RtcVideoView');

jest.mock('react-native-safe-area-context', () => {
  const React = require('react');
  return {
    SafeAreaProvider: ({children}: {children: React.ReactNode}) => children,
    useSafeAreaInsets: () => ({top: 0, bottom: 0, left: 0, right: 0}),
  };
});

test('renders the role choice', async () => {
  let renderer: ReactTestRenderer.ReactTestRenderer;
  await ReactTestRenderer.act(async () => {
    renderer = ReactTestRenderer.create(<App />);
    await Promise.resolve();
  });
  const rendered = JSON.stringify(renderer!.toJSON());
  expect(rendered).toContain('Host a room');
  expect(rendered).toContain('Join a room');
});
