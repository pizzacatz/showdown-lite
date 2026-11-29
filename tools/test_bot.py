"""Test opponent for Showdown Lite. Logs in as a random guest, challenges TARGET, plays random legal moves.

usage: python3 tools/test_bot.py TARGET [FORMAT] [SERVER_URL] [TEAM_JSON_FILE]
Doubles / team preview use the server's "default" choice. TEAM_JSON_FILE is a JSON PokemonSet[] for team formats.
"""
import asyncio, json, random, sys, urllib.request, urllib.parse, websockets
TARGET = sys.argv[1]
FMT = sys.argv[2] if len(sys.argv) > 2 else 'gen9randombattle'
URL = sys.argv[3] if len(sys.argv) > 3 else 'wss://sim3.psim.us/showdown/websocket'
TEAM = open(sys.argv[4]).read().strip() if len(sys.argv) > 4 else 'null'
NAME = 'LiteBot' + str(random.randint(10000, 99999))

async def main():
    async with websockets.connect(URL, origin='https://play.pokemonshowdown.com') as ws:
        async for msg in ws:
            lines = msg.split('\n'); room = lines[0][1:] if lines[0].startswith('>') else ''
            for l in lines:
                if l.startswith('|challstr|'):
                    data = urllib.parse.urlencode({'act': 'getassertion', 'userid': NAME.lower(), 'challstr': l[10:]}).encode()
                    req = urllib.request.Request('https://play.pokemonshowdown.com/action.php', data, headers={'User-Agent': 'Mozilla/5.0 ShowdownLiteTest'})
                    a = urllib.request.urlopen(req).read().decode().strip()
                    await ws.send(f'|/trn {NAME},0,{a}')
                elif l.startswith('|updateuser|') and '|1|' in l:
                    print('bot named', NAME, flush=True)
                    await ws.send(f'|/utm {TEAM}'); await ws.send(f'|/challenge {TARGET}, {FMT}')
                elif l.startswith('|request|') and len(l) > 9:
                    r = json.loads(l[9:])
                    if r.get('wait'): continue
                    await asyncio.sleep(1.5)
                    if r.get('teamPreview') or len(r.get('active') or []) > 1 or len(r.get('forceSwitch') or []) > 1:
                        c = 'default'
                    elif r.get('forceSwitch') or not r.get('active'):
                        ok = [i+1 for i, p in enumerate(r['side']['pokemon']) if not p['active'] and not p['condition'].endswith('fnt')]
                        c = f'switch {random.choice(ok)}' if ok else 'default'
                    else:
                        ok = [i+1 for i, m in enumerate(r['active'][0]['moves']) if not m.get('disabled')]
                        c = f'move {random.choice(ok)}' if ok else 'default'
                    await ws.send(f'{room}|/choose {c}|{r["rqid"]}')
                elif l.startswith(('|win|', '|popup|', '|error|')) or '/error' in l:
                    print(l, flush=True)
                    if l.startswith('|win|'): return
asyncio.run(main())
