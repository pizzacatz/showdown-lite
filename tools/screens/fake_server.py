"""A stand-in for the Pokémon Showdown server, for screenshots: it signs the app in and replays one recorded battle.

It speaks just enough of the protocol for Showdown Lite. Nothing is random and nothing is fetched, so the app
shows the same battle, turn for turn, every time.

  on connect           -> signed in as the fixture's player, with a short format list
  /search or /accept   -> the battle starts: the recording's first chunk (team preview)
  ROOM|/choose ...     -> the next chunk (turn 1's request, then the turn's result and turn 2's request, ...)
  ROOM|/forfeit        -> the last chunk (the result)
  /join ROOM           -> everything sent so far again (the app asks for this after a reconnect)

usage: python3 tools/screens/fake_server.py [PORT] [FIXTURE.json]
"""
import asyncio, json, os, sys, websockets

PORT = int(sys.argv[1]) if len(sys.argv) > 1 else 8813
FIX = json.load(open(sys.argv[2] if len(sys.argv) > 2 else os.path.join(os.path.dirname(__file__), 'fixtures', 'battle.json')))
ROOM, CHUNKS = FIX['room'], FIX['chunks']
ME = next(l.split('|')[3] for m in CHUNKS[0] for l in m.split('\n') if l.startswith('|player|p1|'))
FORMATS = ('|formats|,1|Champions|[Gen 9 Champions] VGC 2026 Reg M-D,5e|[Gen 9 Champions] VGC 2026 Reg M-D (Bo3),1e'
           '|[Gen 9 Champions] Random Doubles Battle,f')
USER = '|updateuser| %s|1|101|{}' % ME

async def serve(ws):
    sent = 0  # chunks of the battle sent so far
    async def chunk(i):
        for m in CHUNKS[i]: await ws.send(m)
    await ws.send('|challstr|4|screens')
    await ws.send(FORMATS)
    await ws.send(USER)
    await ws.send('|updatesearch|{"searching":[],"games":null}')
    async for msg in ws:
        for line in str(msg).split('\n'):
            room, _, cmd = line.partition('|')
            if cmd.startswith('/trn '):
                await ws.send(USER)
            elif cmd.startswith(('/search ', '/accept ')) and sent == 0:
                await ws.send('|updatesearch|{"searching":[],"games":{"%s":"battle"}}' % ROOM)
                await chunk(0); sent = 1
            elif cmd.startswith('/join ') and cmd[6:].strip() == ROOM:
                for i in range(sent): await chunk(i)
            elif room == ROOM and cmd.startswith('/choose ') and sent < len(CHUNKS) - 1:
                await chunk(sent); sent += 1
            elif room == ROOM and cmd.startswith('/forfeit') and sent < len(CHUNKS):
                await chunk(len(CHUNKS) - 1); sent = len(CHUNKS)

async def main():
    async with websockets.serve(serve, '0.0.0.0', PORT):
        print('fake server on', PORT, 'as', ME, flush=True)
        await asyncio.Future()

asyncio.run(main())
