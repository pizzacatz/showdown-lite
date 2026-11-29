# Test opponent: logs in as a guest name, challenges TARGET, picks random legal moves.
import asyncio, json, random, sys, urllib.request, urllib.parse, websockets
TARGET, FMT = sys.argv[1], sys.argv[2] if len(sys.argv) > 2 else 'gen9randombattle'
NAME = 'LiteBot' + str(random.randint(10000, 99999))
async def main():
    async with websockets.connect(sys.argv[3] if len(sys.argv) > 3 else 'wss://sim3.psim.us/showdown/websocket', origin='https://play.pokemonshowdown.com') as ws:
        async for msg in ws:
            lines = msg.split('\n'); room = lines[0][1:] if lines[0].startswith('>') else ''
            for l in lines:
                if l.startswith('|challstr|'):
                    cs = l[10:]
                    data = urllib.parse.urlencode({'act': 'getassertion', 'userid': NAME.lower(), 'challstr': cs}).encode()
                    a = urllib.request.urlopen(urllib.request.Request('https://play.pokemonshowdown.com/action.php', data, headers={'User-Agent': 'Mozilla/5.0 ShowdownLiteTest'})).read().decode().strip()
                    await ws.send(f'|/trn {NAME},0,{a}')
                elif l.startswith('|updateuser|') and '|1|' in l:
                    print('bot named', NAME, flush=True)
                    await ws.send('|/utm null'); await ws.send(f'|/challenge {TARGET}, {FMT}')
                elif l.startswith('|player|') and NAME not in l and TARGET.lower() not in l.lower() and len(l.split('|')) > 3 and l.split('|')[3]:
                    print('matched stranger, forfeiting', l, flush=True); await ws.send(f'{room}|/forfeit'); return
                elif l.startswith('|request|') and len(l) > 9:
                    r = json.loads(l[9:])
                    if r.get('wait'): continue
                    await asyncio.sleep(2)
                    if r.get('forceSwitch') or not r.get('active'):
                        ok = [i+1 for i,p in enumerate(r['side']['pokemon']) if not p['active'] and not p['condition'].endswith('fnt')]
                        c = f'switch {random.choice(ok)}' if ok else 'default'
                    else:
                        ok = [i+1 for i,m in enumerate(r['active'][0]['moves']) if not m.get('disabled')]
                        c = f'move {random.choice(ok)}' if ok else 'default'
                    await ws.send(f'{room}|/choose {c}|{r["rqid"]}')
                elif l.startswith('|win|') or l.startswith('|popup|') or l.startswith('|error|'):
                    print(l, flush=True)
                    if l.startswith('|win|'): return
asyncio.run(main())
