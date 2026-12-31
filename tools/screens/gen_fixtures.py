"""Writes the app data the screenshots are taken with: settings, match history and graded calls.

Everything is made from a fixed seed and a fixed "now", so every run writes the same bytes. The names, teams
and results are invented; none of it is anyone's real play.

usage: python3 tools/screens/gen_fixtures.py OUT_DIR [SERVER_WS_URL]
writes OUT_DIR/sd.xml, history.jsonl, calls.tsv
"""
import hashlib, html, json, os, random, re, sys

OUT = sys.argv[1]
SERVER = sys.argv[2] if len(sys.argv) > 2 else 'ws://10.0.2.2:8813/showdown/websocket'
HERE = os.path.dirname(os.path.abspath(__file__))
NOW = 1797249600000  # 2026-12-14 12:00:00 UTC, the time capture.sh sets the emulator's clock to
DAY = 86_400_000
FMT, FMT_NAME = 'gen9championsvgc2026regmd', '[Gen 9 Champions] VGC 2026 Reg M-D'
BO3, BO3_NAME = FMT + 'bo3', FMT_NAME + ' (Bo3)'
rnd = random.Random(20261214)

def fingerprint(text):  # as Ledger.fingerprint
    blocks = []
    for b in re.split(r'\n\s*\n', text.replace('\r', '').strip()):
        ls = [l.strip() for l in b.split('\n') if l.strip()]
        if ls: blocks.append(''.join(l + '\n' for l in ls))
    blocks.sort()
    return hashlib.sha1('\n'.join(blocks).encode()).digest()[:5].hex()

def species(text): return [b.split('\n')[0].split(' @ ')[0].strip() for b in text.strip().split('\n\n')]

mine_text = open(os.path.join(HERE, 'fixtures', 'team-mine.txt')).read().strip()
other_text = open(os.path.join(HERE, 'fixtures', 'team-theirs.txt')).read().strip()
MINE = species(mine_text)
TEAM_ID, OTHER_ID = 'a1b2c3d4e5', 'f6a7b8c9d0'
VER = fingerprint(mine_text)

# Opposing teams: an archetype name for the notes, six Pokémon, and how hard it is for the Rain team (chance to win).
FOES = [
    ('Sun', ['Torkoal', 'Venusaur', 'Garchomp', 'Kingambit', 'Milotic', 'Sylveon'], 0.38),
    ('Trick Room', ['Hatterene', 'Torkoal', 'Ursaluna', 'Indeedee-F', 'Incineroar', 'Amoonguss'], 0.47),
    ('Sand', ['Tyranitar', 'Excadrill', 'Rillaboom', 'Gholdengo', 'Talonflame', 'Garchomp'], 0.62),
    ('Balance', ['Incineroar', 'Rillaboom', 'Urshifu-Rapid-Strike', 'Flutter Mane', 'Landorus', 'Tornadus'], 0.55),
    ('Tailwind', ['Whimsicott', 'Dragonite', 'Kingambit', 'Primarina', 'Arcanine', 'Meowscarada'], 0.71),
]
NAMES = ['mossy_gate', 'quietriver', 'TwoTurnTom', 'saltmarsh9', 'Harbourlight', 'pine_and_tar', 'Okapi44', 'lanternfish', 'northwall',
         'Brindle', 'cedarsmoke', 'Half_Moon_Bay', 'tin_whistle', 'Vesper12', 'longshadow', 'copperkettle']
MY_LEADS = [(['Pelipper', 'Archaludon'], 0.10), (['Pelipper', 'Basculegion'], 0.02), (['Incineroar', 'Sneasler'], -0.08), (['Whimsicott', 'Archaludon'], -0.02)]
WHY = ['lead', 'play', 'matchup', 'luck', 'timer']
NOTES = ['Led into their Fake Out. Open with Protect on Pelipper next time.', 'Sun went up after my rain: switch Pelipper back in later.',
         'Left Archaludon in on Garchomp one turn too long.', 'Good trade turn 3, then lost the speed tie.']
FIXES = ['Next time I will scout the Protect before the double target.', 'Next time I will keep Incineroar for the endgame.']

battles, elo, t, room = [], 1120, NOW - 29 * DAY, 2724700000
n_set = 0
while t < NOW - 2 * 3_600_000:
    arch, theirs, p = rnd.choice(FOES)
    leads, bonus = rnd.choices(MY_LEADS, weights=[5, 3, 2, 2])[0]
    back = rnd.sample([m for m in MINE if m not in leads], 2)
    their_order = rnd.sample(theirs, 4)
    bo3 = rnd.random() < 0.12
    games = 3 if bo3 else 1
    n_set += bo3
    wins = losses = 0
    for g in range(1, games + 1):
        if bo3 and (wins == 2 or losses == 2): break
        won = rnd.random() < p + bonus
        wins += won; losses += not won
        room += rnd.randint(40, 900)
        delta = (rnd.randint(9, 21) if won else -rnd.randint(8, 19)) if not bo3 else 0
        if not bo3: elo += delta
        e = {'t': t, 'room': 'battle-%s-%d' % (BO3 if bo3 else FMT, room), 'f': BO3 if bo3 else FMT, 'fn': BO3_NAME if bo3 else FMT_NAME,
             'o': rnd.choice(NAMES), 'team': 'Rain', 'rp': '', 'r': 'W' if won else 'L', 'm': ','.join(MINE), 'th': ','.join(theirs),
             'turns': rnd.randint(6, 14), 'elo': -1 if bo3 else elo, 'gb': -1, 'up': False, 'd': delta if not bo3 else -2147483648,
             'mb': ','.join(leads + back), 'ob': ','.join(their_order), 'ml': ','.join(leads), 'ol': ','.join(their_order[:2]),
             'md': 1, 'sc': True, 'ots': True, 'ti': TEAM_ID, 'tv': VER}
        if bo3:
            e['set'] = 'game-bestof3-%s-%d' % (BO3, n_set); e['g'] = g
            if wins == 2 or losses == 2: e['sw'] = 'W' if wins == 2 else 'L'
        if not won and rnd.random() < 0.55:
            e['why'] = rnd.choice(WHY)
            if rnd.random() < 0.5: e['n'] = rnd.choice(NOTES)
            if rnd.random() < 0.4: e['fx'] = rnd.choice(FIXES)
            if rnd.random() < 0.5: e['kt'] = rnd.randint(2, 6)
        if rnd.random() < 0.08: e['st'] = rnd.randint(1, 2)
        if t > NOW - DAY:
            e['fo'] = 'Call their Protect before a double target'; e['fk'] = 'play'
            if rnd.random() < 0.6: e['fh'] = rnd.choice('hhp')
        battles.append(e)
        t += rnd.randint(9, 16) * 60_000
    t += rnd.randint(2, 11) * 3_600_000
battles.reverse()  # the file is newest first
os.makedirs(OUT, exist_ok=True)
open(os.path.join(OUT, 'history.jsonl'), 'w').write(''.join(json.dumps(e, ensure_ascii=False) + '\n' for e in battles))

# graded calls: time, format, kind, subject, call, actual, grade, room, turn, mode
KINDS = [('dmg', ['Hurricane into Torkoal', 'Wave Crash into Garchomp', 'Electro Shot into Milotic'], ['KO', 'Half+', 'Less']),
         ('play', ['Torkoal', 'Garchomp', 'Kingambit', 'Hatterene'], ['Move', 'Protect', 'Switch']),
         ('order', ['Basculegion or Garchomp', 'Sneasler or Venusaur'], ['Mine', 'Theirs']),
         ('lead', ['Their lead'], ['Torkoal + Venusaur', 'Hatterene + Torkoal'])]
rows = []
for i in range(84):
    kind, subjects, answers = rnd.choices(KINDS, weights=[5, 6, 2, 1])[0]
    call = rnd.choice(answers)
    right = rnd.random() < {'dmg': 0.74, 'play': 0.61, 'order': 0.8, 'lead': 0.5}[kind]
    actual = call if right else rnd.choice([a for a in answers if a != call])
    rows.append('\t'.join([str(NOW - rnd.randint(1, 12 * 24) * 3_600_000), FMT, kind, rnd.choice(subjects), call, actual,
                           'right' if right else 'wrong', 'battle-%s-%d' % (FMT, 2724700000 + i), str(rnd.randint(1, 8)), '1']))
rows.sort()
open(os.path.join(OUT, 'calls.tsv'), 'w').write('\n'.join(rows) + '\n')

teams = [{'name': 'Rain', 'text': mine_text, 'id': TEAM_ID, 'head': TEAM_ID + '/' + VER, 'notes': 'Lead Pelipper + Archaludon into most teams. Into Sun, keep Pelipper in the back and reset the weather late.'},
         {'name': 'Sun offense', 'text': other_text, 'id': OTHER_ID, 'head': '', 'notes': ''}]
def s(k, v): return '    <string name="%s">%s</string>\n' % (k, html.escape(v, quote=True))
def b(k, v): return '    <boolean name="%s" value="%s" />\n' % (k, 'true' if v else 'false')
def i(k, v): return '    <int name="%s" value="%d" />\n' % (k, v)
def l(k, v): return '    <long name="%s" value="%d" />\n' % (k, v)
xml = ("<?xml version='1.0' encoding='utf-8' standalone='yes' ?>\n<map>\n"
       + s('name', 'Alder') + s('server', SERVER) + s('teams', json.dumps(teams, ensure_ascii=False)) + i('teamInUse', 0) + s('teamInUseId', TEAM_ID)
       + s('homeFormats', FMT + ',' + BO3) + s('lastFormat', FMT) + s('fn_' + FMT, 'Champions · VGC 2026 Reg M-D') + s('fn_' + BO3, 'Champions · VGC 2026 Reg M-D (Bo3)')
       + i('mode', 1) + b('dark', True) + b('autoUpdate', False) + b('timer', False) + b('vibration', False) + b('notify', False) + b('bgBattles', False)
       + l('usageCheckedAt', NOW) + b('focusOn', True) + s('focusText', 'Call their Protect before a double target') + s('focusKey', 'play')
       + '</map>\n')
open(os.path.join(OUT, 'sd.xml'), 'w').write(xml)
print('fixtures:', len(battles), 'battles,', len(rows), 'calls, Elo', elo)
