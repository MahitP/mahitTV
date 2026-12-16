/* web/welly-words.js: the LG and Samsung Welly's plain requests, secrets, veil and brain choice (as Google TV's). */
'use strict';
var fs = require('fs'), vm = require('vm'), path = require('path');
var box = {window: {}};
vm.runInNewContext(fs.readFileSync(path.join(__dirname, '..', 'web', 'welly-words.js'), 'utf8') + '\nwindow.W = WellyWords;', box);
var W = box.window.W, checks = 0;
function ok(v, m) { checks++; if (!v) throw new Error(m); }
function said(text) { var c = W.parse(text); if (!c) return ''; var a = [], k; for (k in c.args) a.push(k + '=' + c.args[k]); return (c.tool + ' ' + a.join(' ')).trim(); }
function is(text, want) { var got = said(text); ok(got === want, JSON.stringify(text) + ' → ' + JSON.stringify(got) + ', not ' + JSON.stringify(want)); }

is('Hey Welly, call me max power please', 'remember kind=name about=Max Power');
is('I hate horror movies', 'remember kind=taste about=horror movies like=-1');
is('I really love Studio Ghibli', 'remember kind=taste about=studio ghibli like=1');
is('I love it', '');
is('My team is the Lakers', 'remember kind=team about=Lakers like=1');
is('remember that I take my coffee black', 'remember kind=other about=i take my coffee black');
is('forget that', 'forget');
is('forget horror', 'forget what=horror');
is('forget everything', 'forget all=true');
is('stop learning', 'learning on=false');
is('start learning again', 'learning on=true');
is('what do you remember about me?', 'know topic=about_me');
is('Open Netflix', 'launch_app name=netflix');
is("what's the weather like", 'weather');
is('NBA scores', 'scores league=nba');
is('live sports scores', 'scores league=nfl');
is("what's on tonight", 'whats_on');
is('turn the lights off in the living room', 'lights on=false room=living room');
is('turn on all the lights', 'lights on=true room=all');
is('lights on', 'lights on=true room=');
is('turn off the kitchen lights', 'lights on=false room=kitchen');
is("kids' room lights on", "lights on=true room=kids' room");
is('turn the lights off in my room', 'lights on=false room=mine');
is('turn on the reading lamp', 'lights on=true room=reading fixture=lamp');
is('switch off the lights in the garage', 'lights on=false room=garage');
is('turn the fan off and play Dune', '');
is('turn off the fan', 'lights on=false room=fan');
is('pick up where I left off', 'continue_watching');
is('tell me a joke', '');
is('My favourite movie is Dune', 'remember kind=taste about=dune like=1');
is("I'm obsessed with Severance", 'remember kind=taste about=severance like=1');
is("I'm so sick of superhero origin stories", '');
is("I'm tired of horror", 'remember kind=taste about=horror like=-1');
is("I'm into it", '');
ok(W.chat(W.parse('I love Dune')) && !W.chat(W.parse('forget that')), 'what a brain may react to');
ok(W.personal(W.parse('call me Max')) && !W.personal(W.parse('open netflix')), 'personal');
ok(W.googleTvOnly('pause') && W.googleTvOnly('turn the volume up') && W.googleTvOnly('When I say movie night, lights off') &&
  W.googleTvOnly('find me a heist movie') && !W.googleTvOnly('tell me a joke'), 'Google TV only');

ok(W.secret('my password is hunter2') && W.secret('call 555 123 4567') && W.secret('me@example.com') && W.secret('I live at 12 Oak Street'), 'secrets');
ok(!W.secret('I like 1917') && !W.secret('call me Max'), 'not secrets');

var list = [];
ok(W.tell(list, 'name', 'Max', 0, 1) === '' && W.tell(list, 'name', 'Maxi', 0, 2) === '' && list.length === 1 && W.name(list) === 'Maxi', 'one name');
ok(W.tell(list, 'taste', 'horror', -1, 3) === '' && W.line(list[1]) === "Doesn't like horror", 'a dislike');
ok(W.tell(list, 'other', 'my pin is 1234', 0, 4) === 'secret' && list.length === 2, 'no secrets kept');
ok(W.forget(list, 'horr').length === 1 && list.length === 1 && W.forget(list).length === 1 && list.length === 0, 'forget');
ok(W.notice(list, [], 'genre', 'heist films', 1, 5) && W.line(list[0]) === 'Seems to like heist films', 'picked up');
ok(!W.notice(list, [W.mark('cats')], 'title', 'Cats', 1, 6) && !W.notice(list, [], 'other', 'has a doctor appointment', 0, 6) &&
  W.notice(list, [], 'title', 'Doctor Who', 1, 6), 'not what they took back, nor their health');
ok(W.tell(list, 'taste', 'heist films', -1, 7) === '' && !W.notice(list, [], 'genre', 'heist films', 1, 8) && list.length === 2, 'what they say wins');
list.length = 0;
for (var i = 0; i < W.TOLD; i++) W.tell(list, 'other', 'fact ' + i, 0, i);
ok(W.tell(list, 'other', 'one more', 0, 999) === 'full', '200 at most');

var v = new W.Veil('Robin', ['Robin', 'Alex'], 'Max');
var hidden = v.hide('Robin and Alex, also Max, at 192.168.1.20; Maxwell stays');
ok(hidden === '{name} and {p2}, also {name}, at {ip1}; Maxwell stays', 'hide: ' + hidden);
ok(v.show('Hi {name}, {p2} too, {p9} gone. {ip1}') === 'Hi Robin, Alex too, gone. 192.168.1.20', 'show: ' + v.show('Hi {name}, {p2} too, {p9} gone. {ip1}'));

ok(W.where('', 'manager', false, true) === 'online' && W.where('', 'guest', true, true) === 'mac' && W.where('online', 'guest', false, true) === 'tv', 'Guest never online');
ok(W.where('tv', 'manager', true, true) === 'tv' && W.where('mac', 'standard', false, true) === 'tv' && W.where('', 'standard', false, false) === 'tv', 'where');
console.log('web-welly-words-test: ' + checks + ' checks passed');
