import {emptyEvent, initialState} from '../src/session/model';
import {reduceSession} from '../src/session/reducer';

describe('session reducer', () => {
  it('moves to the host setup screen', () => {
    const next = reduceSession(initialState, {source: 'ui', type: 'choose-host'});
    expect(next.phase).toBe('host-idle');
    expect(next.role).toBe('host');
  });

  it('records the room when the local server starts', () => {
    const hosting = reduceSession(initialState, {source: 'ui', type: 'choose-host'});
    const next = reduceSession(hosting, {
      source: 'native',
      event: emptyEvent({
        type: 'server-started',
        state: 'HOSTING',
        role: 'host',
        roomId: 'AB12CD',
        ip: '192.168.1.8',
        port: 9090,
        reason: 'Room is open',
      }),
    });
    expect(next.phase).toBe('host-live');
    expect(next.roomId).toBe('AB12CD');
    expect(next.ip).toBe('192.168.1.8');
  });

  it('keeps a single row when the same host is discovered twice', () => {
    const browsing = reduceSession(initialState, {source: 'ui', type: 'choose-client'});
    const found = emptyEvent({
      type: 'host-found',
      deviceName: 'LanCall-AB12CD',
      ip: '192.168.1.8',
      port: 9090,
      roomId: 'AB12CD',
    });
    const once = reduceSession(browsing, {source: 'native', event: found});
    const twice = reduceSession(once, {source: 'native', event: found});
    expect(twice.discovered).toHaveLength(1);
  });

  it('returns the host to the live room after a call ends', () => {
    const live = reduceSession(
      reduceSession(initialState, {source: 'ui', type: 'choose-host'}),
      {
        source: 'native',
        event: emptyEvent({
          type: 'incoming-call',
          state: 'INCOMING',
          role: 'host',
          deviceName: 'Pixel',
          roomId: 'AB12CD',
        }),
      },
    );
    expect(live.phase).toBe('incoming');
    const ended = reduceSession(live, {
      source: 'native',
      event: emptyEvent({
        type: 'call-ended',
        state: 'HOSTING',
        role: 'host',
        roomId: 'AB12CD',
        reason: 'Call ended',
      }),
    });
    expect(ended.phase).toBe('host-live');
    expect(ended.remoteReady).toBe(false);
  });

  it('shows a declined call on the guest screen', () => {
    const joined = {
      ...initialState,
      phase: 'outgoing' as const,
      role: 'client' as const,
      roomId: 'AB12CD',
    };
    const next = reduceSession(joined, {
      source: 'native',
      event: emptyEvent({
        type: 'call-rejected',
        state: 'JOINED',
        role: 'client',
        reason: 'Declined',
        roomId: 'AB12CD',
      }),
    });
    expect(next.phase).toBe('client-live');
    expect(next.error).toBe('Declined');
  });

  it('keeps the call screen up while reconnecting', () => {
    const inCall = {...initialState, phase: 'in-call' as const, role: 'client' as const, roomId: 'AB12CD'};
    const next = reduceSession(inCall, {
      source: 'native',
      event: emptyEvent({
        type: 'reconnecting',
        state: 'RECONNECTING',
        role: 'client',
        roomId: 'AB12CD',
        reason: 'Connection lost',
      }),
    });
    expect(next.phase).toBe('reconnecting');
    expect(next.roomId).toBe('AB12CD');
  });

  it('does not wipe a chosen role when the engine is idle', () => {
    const hosting = reduceSession(initialState, {source: 'ui', type: 'choose-host'});
    const next = reduceSession(hosting, {
      source: 'native',
      event: emptyEvent({type: 'snapshot', state: 'IDLE', role: 'none'}),
    });
    expect(next.phase).toBe('host-idle');
  });

  it('ignores a late server-stopped event after leaving', () => {
    const next = reduceSession(initialState, {
      source: 'native',
      event: emptyEvent({type: 'server-stopped', state: 'IDLE', role: 'none'}),
    });
    expect(next.phase).toBe('role');
  });
});
