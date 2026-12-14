"""Records one battle from a Pokémon Showdown server as the fixture the fake server replays.

Only needed to make a new fixtures/battle.json (a different matchup, a newer protocol). It plays both sides
itself: "Alder" (the side the app will show as you) with fixed choices, "Bianca" with the server's defaults.
Everything Alder's connection receives in the battle room is saved, cut into chunks at Alder's choices.

usage: python3 tools/screens/record_battle.py SERVER_WS_URL FORMAT_ID MINE.json THEIRS.json OUT.json [SHOWN_FORMAT_ID "SHOWN FORMAT NAME"]
  SERVER_WS_URL  a local server started with --no-security, e.g. ws://localhost:8000/showdown/websocket
  MINE/THEIRS    teams as JSON (node pokemon-showdown json-team < team.txt)
  SHOWN_…        optional: write the recording as if it were this format (a local server may lack the newest one)
"""
import asyncio, json, sys, websockets

URL, FMT, MINE, THEIRS, OUT = sys.argv[1:6]
SHOWN = sys.argv[6:8]
# Alder's choices, in order: the preview pick, then one per request. After the last one Alder forfeits.
# Turn 1 is two Protects, so nothing of Alder's can faint and the next request is an ordinary turn again.
CHOICES = ['team 1256', 'move 4, move 4']

async def login(ws, name):
    async for msg in ws:
        if '|challstr|' in msg:
            await ws.send(f'|/trn {name},0,')
        if f'|updateuser| {name}|1|' in msg or f'|updateuser|{name}|1|' in msg:
            return

async def main():
    async with websockets.connect(URL) as a, websockets.connect(URL) as b:
        await login(a, 'Alder'); await login(b, 'Bianca')
        await b.send('|/utm ' + open(THEIRS).read().strip())
        await a.send('|/utm ' + open(MINE).read().strip())
        await a.send(f'|/challenge Bianca, {FMT}')

        async def bianca():
            async for msg in b:
                lines = msg.split('\n'); room = lines[0][1:] if lines[0].startswith('>') else ''
                for l in lines:
                    if l.startswith('|pm|') and '/challenge' in l:
                        await b.send('|/accept Alder')
                    elif l.startswith('|request|') and len(l) > 9 and not json.loads(l[9:]).get('wait'):
                        await asyncio.sleep(0.3)
                        await b.send(f'{room}|/choose default')
        bt = asyncio.create_task(bianca())

        chunks, cur, sent, room = [], [], 0, None
        async def close_chunk():
            nonlocal cur, sent
            chunks.append(cur); cur = []
            if sent < len(CHOICES):
                await asyncio.sleep(0.5)
                await a.send(f'{room}|/choose {CHOICES[sent]}')
            else:
                await a.send(f'{room}|/forfeit')
            sent += 1
        async for msg in a:
            if not msg.startswith('>battle-'): continue
            room = msg.split('\n')[0][1:]
            cur.append(msg)
            if any(l.startswith('|win|') or l == '|tie' for l in msg.split('\n')):
                chunks.append(cur); break
            for l in msg.split('\n'):
                if l.startswith('|request|') and len(l) > 9:
                    r = json.loads(l[9:])
                    if not r.get('wait'): await close_chunk()
        bt.cancel()
    text = json.dumps({'room': room, 'chunks': chunks}, ensure_ascii=False, indent=1)
    if SHOWN:
        text = text.replace(FMT, SHOWN[0])
        old = next((l.split('|')[2] for c in chunks for m in c for l in m.split('\n') if l.startswith('|tier|')), None)
        if old: text = text.replace(old, SHOWN[1])
    open(OUT, 'w').write(text + '\n')
    print('recorded', len(chunks), 'chunks from', room)

asyncio.run(asyncio.wait_for(main(), 60))
