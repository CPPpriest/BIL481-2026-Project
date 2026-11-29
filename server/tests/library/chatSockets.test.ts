import { createServer, Server as HttpServer } from 'http';
import { AddressInfo } from 'net';
import { Server } from 'socket.io';
import { io as connect, Socket as ClientSocket } from 'socket.io-client';
import { JwtTokenService } from '../../src/auth/TokenService';
import { LibraryRoom } from '../../src/library/LibraryRoom';
import { ChatBubble } from '../../src/library/RoomState';
import {
  ChatResult,
  MAX_MESSAGE_LENGTH,
  registerChatHandlers,
  validateEmoji,
  validateMessage,
} from '../../src/sockets/chatHandlers';
import { registerLibraryHandlers } from '../../src/sockets/libraryHandlers';
import { socketAuth } from '../../src/sockets/socketAuth';

/** Chat of UC1 (FR-5, AC-1.9, AC-1.10): the 140-character limit and delivery to everyone in the room. */

describe('validateMessage', () => {
  it('accepts text of exactly 140 characters', () => {
    expect(validateMessage('a'.repeat(MAX_MESSAGE_LENGTH))).toEqual({ ok: true, text: 'a'.repeat(140) });
  });

  it('rejects text of 141 characters', () => {
    expect(validateMessage('a'.repeat(MAX_MESSAGE_LENGTH + 1))).toEqual({ ok: false, error: 'MESSAGE_TOO_LONG' });
  });

  it('counts an emoji as one character, not two', () => {
    expect(validateMessage('😀'.repeat(MAX_MESSAGE_LENGTH)).ok).toBe(true);
  });

  it('rejects empty, blank and non-string input', () => {
    expect(validateMessage('')).toEqual({ ok: false, error: 'EMPTY_MESSAGE' });
    expect(validateMessage('   ')).toEqual({ ok: false, error: 'EMPTY_MESSAGE' });
    expect(validateMessage(42)).toEqual({ ok: false, error: 'EMPTY_MESSAGE' });
    expect(validateMessage(undefined)).toEqual({ ok: false, error: 'EMPTY_MESSAGE' });
  });

  it('trims surrounding spaces and keeps HTML as plain text', () => {
    expect(validateMessage('  <b>hi</b>  ')).toEqual({ ok: true, text: '<b>hi</b>' });
  });
});

describe('validateEmoji', () => {
  it('accepts single emojis and emoji sequences', () => {
    expect(validateEmoji('👍').ok).toBe(true);
    expect(validateEmoji('❤️').ok).toBe(true);
    expect(validateEmoji('👩‍💻').ok).toBe(true);
  });

  it('rejects letters, digits, mixed text and non-strings', () => {
    expect(validateEmoji('hello')).toEqual({ ok: false, error: 'INVALID_EMOJI' });
    expect(validateEmoji('1')).toEqual({ ok: false, error: 'INVALID_EMOJI' });
    expect(validateEmoji('👍a')).toEqual({ ok: false, error: 'INVALID_EMOJI' });
    expect(validateEmoji('')).toEqual({ ok: false, error: 'INVALID_EMOJI' });
    expect(validateEmoji(null)).toEqual({ ok: false, error: 'INVALID_EMOJI' });
  });
});

describe('chat over Socket.io', () => {
  const tokens = new JwtTokenService('test-secret-that-is-at-least-32-characters-long');
  let httpServer: HttpServer;
  let io: Server;
  let url: string;
  const clients: ClientSocket[] = [];

  beforeEach((done) => {
    httpServer = createServer();
    io = new Server(httpServer);
    io.use(socketAuth(tokens));
    const room = new LibraryRoom();
    registerLibraryHandlers(io, room);
    registerChatHandlers(io, room);
    httpServer.listen(0, () => {
      url = `http://localhost:${(httpServer.address() as AddressInfo).port}`;
      done();
    });
  });

  afterEach((done) => {
    clients.splice(0).forEach((c) => c.disconnect());
    io.close(() => done());
  });

  function connectAs(userId: number, username: string): Promise<ClientSocket> {
    const socket = connect(url, { auth: { token: tokens.issue({ userId, username }) }, transports: ['websocket'] });
    clients.push(socket);
    return new Promise((resolve, reject) => {
      socket.on('connect', () => resolve(socket));
      socket.on('connect_error', reject);
    });
  }

  function ask<T>(socket: ClientSocket, event: string, payload?: unknown): Promise<T> {
    return new Promise((resolve) => socket.emit(event, payload, (result: T) => resolve(result)));
  }

  function join(socket: ClientSocket): Promise<unknown> {
    return new Promise((resolve) => socket.emit('library:join', resolve));
  }

  function nextBubble(socket: ClientSocket): Promise<ChatBubble> {
    return new Promise((resolve) => socket.once('chat:new', resolve));
  }

  it('sends a message to everyone in the library, the sender included', async () => {
    const ayse = await connectAs(1, 'ayse');
    const can = await connectAs(2, 'can');
    await join(ayse);
    await join(can);
    const toAyse = nextBubble(ayse);
    const toCan = nextBubble(can);

    const result = await ask<ChatResult>(ayse, 'chat:message', { text: 'merhaba' });

    expect(result).toEqual({ ok: true });
    for (const bubble of [await toAyse, await toCan]) {
      expect(bubble).toMatchObject({ userId: 1, username: 'ayse', kind: 'text', content: 'merhaba' });
    }
  });

  it('sends an emoji as a chat bubble of kind emoji', async () => {
    const ayse = await connectAs(1, 'ayse');
    await join(ayse);
    const bubble = nextBubble(ayse);

    expect(await ask<ChatResult>(ayse, 'chat:emoji', { emoji: '👍' })).toEqual({ ok: true });
    expect(await bubble).toMatchObject({ kind: 'emoji', content: '👍' });
  });

  it('rejects a 141-character message and nobody receives it', async () => {
    const ayse = await connectAs(1, 'ayse');
    const can = await connectAs(2, 'can');
    await join(ayse);
    await join(can);
    const received: ChatBubble[] = [];
    can.on('chat:new', (b: ChatBubble) => received.push(b));

    const result = await ask<ChatResult>(ayse, 'chat:message', { text: 'x'.repeat(141) });
    await new Promise((r) => setTimeout(r, 100));

    expect(result).toEqual({ ok: false, error: 'MESSAGE_TOO_LONG' });
    expect(received).toHaveLength(0);
  });

  it('rejects chat from a user who is not in the library', async () => {
    const ayse = await connectAs(1, 'ayse');
    expect(await ask<ChatResult>(ayse, 'chat:message', { text: 'hi' })).toEqual({ ok: false, error: 'NOT_IN_LIBRARY' });
  });
});
