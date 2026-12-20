const {
  afterEach,
  beforeEach,
  describe,
  expect,
  it,
} = require('./test-utils/jest');
const { createTempRepo, lines } = require('./test-utils/repo');
const { checkCommit, main, parseArgs } = require('./check-commits');

const commit = (subject, body = '', merge = false) => ({
  sha: 'abc1234',
  merge,
  subject,
  body: body ? `${subject}\n\n${body}\n` : `${subject}\n`,
});

describe('checkCommit', () => {
  it.each([
    'fix(bt): reconnect pads and stop slot restart flap',
    'feat: add a release workflow',
    'docs(readme)!: document the root boundary',
    'chore(deps): bump agp to 8.8',
  ])('accepts %s', (subject) => {
    expect(checkCommit(commit(subject))).toEqual([]);
  });

  it.each([
    ['Add Dock Pad 2–4 virtual gamepads in the mirror daemon.'],
    ['fix: '],
    ['Fix(bt): capitalised type'],
    ['feature: unknown type'],
    ['fix(Bt): uppercase scope'],
  ])('rejects the subject %j', (subject) => {
    expect(checkCommit(commit(subject))[0]).toContain(
      'subject is not a Conventional Commit',
    );
  });

  it('rejects long subjects and leftover fixup commits', () => {
    expect(checkCommit(commit(`fix: ${'x'.repeat(100)}`))).toEqual([
      'subject is longer than 100 characters',
    ]);
    expect(checkCommit(commit('fixup! fix: something'))).toEqual(
      expect.arrayContaining([
        'fixup, squash, or WIP commit left in the branch',
      ]),
    );
  });

  it.each([
    'Co-authored-by: Grok Build <cursoragent@cursor.com>',
    'Co-Authored-By: Claude <noreply@anthropic.com>',
    'co-authored-by: GitHub Copilot <copilot@github.com>',
  ])('rejects the AI trailer %s', (trailer) => {
    expect(checkCommit(commit('fix: thing', trailer))).toEqual([
      `AI attribution trailer: "${trailer}"`,
    ]);
  });

  it('allows a human co-author', () => {
    expect(
      checkCommit(commit('fix: thing', 'Co-authored-by: Mathias Ir <m@example.com>')),
    ).toEqual([]);
  });

  it('rejects other attribution lines', () => {
    expect(checkCommit(commit('fix: thing', 'Made-with: Cursor'))).toEqual([
      'AI attribution: Made-with trailer',
    ]);
    expect(
      checkCommit(commit('fix: thing', 'Generated with Claude Code')),
    ).toEqual(['AI attribution: "Generated with/by" line']);
    expect(checkCommit(commit('fix: thing', '\u{1F916} written by a bot'))).toEqual([
      'AI attribution: robot emoji attribution',
    ]);
  });

  it('exempts merge subjects but still checks merge bodies', () => {
    expect(checkCommit(commit('Merge branch x', '', true))).toEqual([]);
    expect(
      checkCommit(
        commit(
          'Merge upstream',
          'Co-authored-by: Grok Build <cursoragent@cursor.com>',
          true,
        ),
      ),
    ).toEqual([
      'AI attribution trailer: "Co-authored-by: Grok Build <cursoragent@cursor.com>"',
    ]);
  });
});

describe('check-commits parseArgs', () => {
  it('defaults the base and parses --base', () => {
    expect(parseArgs([])).toEqual({ base: 'origin/main' });
    expect(parseArgs(['--base', 'main'])).toEqual({ base: 'main' });
  });

  it.each([
    [['--base'], '--base needs a value'],
    [['--base', '--x'], '--base needs a value'],
    [['--all'], 'Unknown argument --all'],
  ])('rejects %j', (argv, message) => {
    expect(() => parseArgs(argv)).toThrow(message);
  });
});

describe('check-commits main', () => {
  let repo;
  let out;
  let err;

  const run = (argv) =>
    main(argv, {
      cwd: repo.dir,
      stdout: (text) => out.push(text),
      stderr: (text) => err.push(text),
    });

  beforeEach(() => {
    out = [];
    err = [];
    repo = createTempRepo();
    repo.write('a.txt', lines(1));
    repo.commit('chore: base');
    repo.git('branch', 'base');
  });

  afterEach(() => repo.remove());

  it('passes clean Conventional commits and merges', () => {
    repo.git('checkout', '-q', '-b', 'topic');
    repo.write('b.txt', lines(1));
    repo.commit('feat(topic): add b');
    repo.git('checkout', '-q', 'main');
    repo.write('c.txt', lines(1));
    repo.commit('fix: add c');
    repo.git('merge', '-q', '--no-ff', '-m', 'Merge branch topic', 'topic');

    expect(run(['--base', 'base'])).toBe(0);
    expect(out).toEqual(['3 commit(s) since base, 0 with problems.']);
    expect(err).toEqual([]);
  });

  it('fails and lists every problem commit', () => {
    repo.write('b.txt', lines(1));
    repo.commit('Add b');
    repo.write('c.txt', lines(1));
    repo.commit(
      'fix(bt): reconnect\n\nCo-authored-by: Grok Build <cursoragent@cursor.com>',
    );

    expect(run(['--base', 'base'])).toBe(1);
    expect(out).toEqual(['2 commit(s) since base, 2 with problems.']);
    const text = err.join('\n');
    expect(text).toContain('Add b');
    expect(text).toContain('subject is not a Conventional Commit');
    expect(text).toContain(
      'AI attribution trailer: "Co-authored-by: Grok Build <cursoragent@cursor.com>"',
    );
  });

  it('reports no commits for an empty range', () => {
    expect(run(['--base', 'HEAD'])).toBe(0);
    expect(out).toEqual(['0 commit(s) since HEAD, 0 with problems.']);
  });

  it('fails on a bad base and on bad arguments', () => {
    expect(run(['--base', 'no-such-ref'])).toBe(1);
    expect(err[0]).toContain('Could not read commits against no-such-ref');
    expect(run(['--bogus'])).toBe(2);
  });
});
