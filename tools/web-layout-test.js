'use strict';

/* web/layout.js, as AppLayoutTest and FolderNamesTest check the Android app's: the cursor's line, outline, line…, what
 * OK does there, the saved layout over what the TV has, and a new folder's names. */
var assert = require('assert');
var L = require('../web/layout.js');

function board() {
  return new L.Board(['A', 'B', 'C', 'D', 'E', 'F'],
    ['g0', 'folder:apple', 'g2', 'g3', 'g4', 'g5', 'g6', 'g7', 'g8', 'g9', 'g10', 'g11', 'g12'],
    {'folder:apple': ['music', 'guide:facetime']},
    {A: 1, B: 1, C: 1, D: 1, E: 1, F: 1, g0: 1, g2: 1, g3: 1, g4: 1, g5: 1, music: 1}, 6, Infinity);
}
function at(b, row, pos, msg) { assert.deepStrictEqual([b.row, b.pos], [row, pos], msg); }

// The cursor
var b = board();
assert.ok(b.lift(L.FROM_DOCK, 2, null));
assert.deepStrictEqual(b.dock, ['A', 'B', 'D', 'E', 'F'], 'the Dock closes up');
at(b, L.DOCK, 4, 'on the line where it was');
assert.strictEqual(b.action(), L.NONE);
b.move(1, 0);
assert.strictEqual(b.target(), 'D', '→ outlines the next app');
b.move(1, 0);
assert.deepStrictEqual([b.before(), b.after()], ['D', 'E'], 'then the next line');
for (var i = 0; i < 4; i++) b.move(1, 0);
assert.ok(!b.move(1, 0), 'the Dock\'s end');
b.move(0, 1);
at(b, 0, 10, '↓ the same line in the grid');
b.move(1, 0);
b.move(1, 0);
at(b, 0, 12, 'the end of the first row');
b.move(1, 0);
at(b, 1, 1, '→ the next row\'s first app, no second line');
b.move(-1, 0);
at(b, 1, 0, '← the line before it');

// OK
b = board();
b.lift(L.FROM_GRID, 3, null);
b.move(1, 0);
assert.strictEqual(b.action(), L.NEW_FOLDER);
b.drop('folder:u9');
assert.deepStrictEqual(b.folders['folder:u9'], ['g4', 'g3'], 'a new folder: the outlined app, then the moved one');
assert.strictEqual(b.grid[3], 'folder:u9');
b = board();
b.lift(L.FROM_GRID, 2, null);
b.move(0, -1);
b.move(1, 0);
assert.strictEqual(b.action(), L.SWAP);
b.drop('x');
assert.deepStrictEqual(b.dock, ['A', 'B', 'g2', 'D', 'E', 'F'], 'swapped into the Dock');
assert.strictEqual(b.grid[2], 'C', 'and C where g2 was');
b = board();
b.lift(L.FROM_FOLDER, 0, 'folder:apple');
b.move(0, -1);
b.move(-1, 0);
b.drop('x');
assert.strictEqual(b.grid[1], 'guide:facetime', 'a folder down to one app is that app');
assert.ok(b.dissolved['folder:apple']);
b = board();
b.lift(L.FROM_GRID, 1, null);
b.move(1, 0);
at(b, 0, 4, 'a folder skips outlines');
assert.ok(!b.move(0, -1), 'and stays out of the Dock');

// The saved layout
var natural = ['netflix', 'folder:apple', 'hulu', 'spotify', 'folder:tcl'];
var auto = {'folder:apple': ['music', 'guide:facetime', 'guide:fitness'], 'folder:tcl': ['t1', 't2', 't3']};
var l = L.read({grid: [], folders: [{key: 'folder:u1', name: 'Watch', apps: ['hulu', 't1', 'gone']}]});
var out = {};
assert.deepStrictEqual(L.arrange(l, natural, auto, [], out), ['netflix', 'folder:apple', 'spotify', 'folder:tcl', 'folder:u1']);
assert.deepStrictEqual(out['folder:u1'], ['hulu', 't1']);
assert.deepStrictEqual(out['folder:tcl'], ['t2', 't3']);
assert.deepStrictEqual(L.order(['n', 'a', 'b', 'c'], ['c', 'a', 'b']), ['c', 'a', 'b', 'n'], 'a new app at the end, whatever its name');

// Names
function first(labels, ids, name) { assert.strictEqual(L.suggest(labels, ids)[0], name, labels.join(' + ')); }
first(['Netflix', 'Hulu'], ['com.netflix.ninja', 'com.hulu.plus'], 'Streaming');
first(['YouTube', 'YouTube Music'], ['youtube.leanback.v4', 'youtube.music'], 'YouTube');
first(['Spotify', 'Apple Music'], ['spotify-beehive', 'com.apple.music'], 'Music');
first(['Netflix', 'Spotify'], ['netflix', 'spotify-beehive'], 'Entertainment');
first(['YouTube', 'Spotify'], ['youtube.leanback.v4', 'spotify-beehive'], 'Entertainment');   // not 'Sports' (lea-nba-ck)
assert.ok(L.suggest(['Aaa', 'Bbb'], ['x.aaa', 'y.bbb']).length >= 3, 'always a few');
// The Play/Pause menu (tvOS 9.2), as AppLayoutTest.menu
b = board();
b.lift(L.FROM_GRID, 2, null);   // g2
assert.ok(b.canMakeFolder() && !b.canLeaveFolder(), 'from All Apps: New Folder, not out of a folder');
assert.deepStrictEqual(b.intoFolders(), ['folder:apple']);
assert.strictEqual(b.folderAlone('folder:u1'), L.NEW_FOLDER);
assert.deepStrictEqual(b.grid.slice(0, 4), ['g0', 'folder:apple', 'folder:u1', 'g3'], 'the new folder where g2 was');
assert.deepStrictEqual(b.folders['folder:u1'], ['g2'], 'holding just g2, kept at one app');
b.lift(L.FROM_GRID, 3, null);   // g3
assert.deepStrictEqual(b.intoFolders(), ['folder:apple', 'folder:u1']);
assert.strictEqual(b.into('folder:u1'), L.ADD);
assert.deepStrictEqual(b.folders['folder:u1'], ['g2', 'g3'], 'last in it');
b.lift(L.FROM_FOLDER, 0, 'folder:u1');   // g2, out again
assert.deepStrictEqual(b.intoFolders(), ['folder:apple'], 'not back into the folder it came out of');
assert.strictEqual(b.outOfFolder(), L.PLACE);
assert.deepStrictEqual(b.grid.slice(1, 4), ['folder:apple', 'folder:u1', 'g2'], 'right after the folder');
assert.deepStrictEqual(b.folders['folder:u1'], ['g3'], 'the person\'s folder keeps its one app');
b.lift(L.FROM_FOLDER, 0, 'folder:apple');
b.outOfFolder();
assert.ok(!b.folders['folder:apple'] && b.dissolved['folder:apple'], 'the TV\'s folder at one app is that app');
b.lift(L.FROM_FOLDER, 0, 'folder:u1');
b.outOfFolder();
assert.ok(b.grid.indexOf('folder:u1') < 0 && b.dissolved['folder:u1'], 'an empty folder goes');
b.lift(L.FROM_DOCK, 0, null);
b.folderAlone('folder:u2');
assert.strictEqual(b.grid[0], 'folder:u2', 'from the Dock: first in All Apps');
b.lift(L.FROM_GRID, 0, null);
assert.ok(!b.canMakeFolder() && !b.intoFolders().length, 'a folder: no New Folder, no Move to');
b.drop('folder:x');
b = new L.Board(['A'], ['g0'], {}, {A: 1, g0: 1}, 6, 6);
b.lift(L.FROM_DOCK, 0, null);
assert.ok(!b.canMakeFolder(), 'the Dock\'s only app stays in the Dock');
out = {};
var one = L.arrange(L.read({grid: [], folders: [{key: 'folder:u9', name: 'Mine', apps: ['com.a']}]}), ['com.a', 'com.d'], {}, [], out);
assert.ok(one.indexOf('folder:u9') >= 0 && out['folder:u9'].length === 1, 'a one-app folder of yours loads as a folder');

console.log('web-layout-test: ok');
