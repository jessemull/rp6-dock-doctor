#!/usr/bin/env node
const { createGit } = require('./review-lib');

const USAGE =
  'Usage: node .cursor/review/scripts/check-commits.js [--base <ref>]  (default origin/main)';

const TYPES = [
  'feat',
  'fix',
  'docs',
  'style',
  'refactor',
  'perf',
  'test',
  'build',
  'ci',
  'chore',
  'revert',
];
const SUBJECT_PATTERN = new RegExp(
  `^(${TYPES.join('|')})(\\([a-z0-9][a-z0-9-]*\\))?!?: \\S`,
);
const MAX_SUBJECT = 100;
const AI_NAMES =
  /(cursor|grok|claude|anthropic|copilot|openai|chatgpt|codex|gemini|devin|aider)/i;
const ATTRIBUTION_PATTERNS = [
  { pattern: /^made-with:/im, label: 'Made-with trailer' },
  { pattern: /generated (with|by) /i, label: '"Generated with/by" line' },
  { pattern: /\u{1F916}/u, label: 'robot emoji attribution' },
];

const RECORD = '\u001e';
const FIELD = '\u001f';

const parseArgs = (argv) => {
  const options = { base: 'origin/main' };
  for (let index = 0; index < argv.length; index += 1) {
    const arg = argv[index];
    if (arg === '--base') {
      const value = argv[index + 1];
      if (value === undefined || value.startsWith('--')) {
        throw new Error('--base needs a value');
      }
      options.base = value;
      index += 1;
    } else {
      throw new Error(`Unknown argument ${arg}`);
    }
  }
  return options;
};

const readCommits = (git, base) => {
  const baseSha = git(['merge-base', base, 'HEAD']).trim();
  const output = git([
    'log',
    `--format=%h${FIELD}%p${FIELD}%s${FIELD}%B${RECORD}`,
    `${baseSha}..HEAD`,
  ]);
  return output
    .split(RECORD)
    .map((record) => record.replace(/^\n/, ''))
    .filter((record) => record.trim() !== '')
    .map((record) => {
      const [sha, parents, subject, body] = record.split(FIELD);
      return {
        sha,
        merge: parents.trim().split(' ').length > 1,
        subject,
        body,
      };
    });
};

const checkCommit = (commit) => {
  const problems = [];
  if (!commit.merge) {
    if (!SUBJECT_PATTERN.test(commit.subject)) {
      problems.push(
        `subject is not a Conventional Commit (${TYPES.join('|')}(scope): summary)`,
      );
    }
    if (commit.subject.length > MAX_SUBJECT) {
      problems.push(`subject is longer than ${MAX_SUBJECT} characters`);
    }
    if (/^(fixup!|squash!|wip\b)/i.test(commit.subject)) {
      problems.push('fixup, squash, or WIP commit left in the branch');
    }
  }
  for (const line of commit.body.split('\n')) {
    const coAuthor = line.match(/^co-authored-by:\s*(.+)$/i);
    if (coAuthor && AI_NAMES.test(coAuthor[1])) {
      problems.push(`AI attribution trailer: "${line.trim()}"`);
    }
  }
  for (const { pattern, label } of ATTRIBUTION_PATTERNS) {
    if (pattern.test(commit.body)) {
      problems.push(`AI attribution: ${label}`);
    }
  }
  return problems;
};

const main = (argv, deps = {}) => {
  const cwd = deps.cwd || process.cwd();
  const git = deps.git || createGit(cwd);
  const stdout = deps.stdout || ((text) => process.stdout.write(`${text}\n`));
  const stderr = deps.stderr || ((text) => process.stderr.write(`${text}\n`));

  let options;
  try {
    options = parseArgs(argv);
  } catch (error) {
    stderr(`${error.message}\n\n${USAGE}`);
    return 2;
  }

  let commits;
  try {
    commits = readCommits(git, options.base);
  } catch (error) {
    stderr(`Could not read commits against ${options.base}: ${error.message}`);
    return 1;
  }

  let failed = 0;
  for (const commit of commits) {
    const problems = checkCommit(commit);
    if (problems.length > 0) {
      failed += 1;
      stderr(`${commit.sha} ${commit.subject}`);
      for (const problem of problems) {
        stderr(`  - ${problem}`);
      }
    }
  }
  stdout(
    `${commits.length} commit(s) since ${options.base}, ${failed} with problems.`,
  );
  return failed > 0 ? 1 : 0;
};

if (require.main === module) {
  process.exitCode = main(process.argv.slice(2));
}

module.exports = { checkCommit, main, parseArgs };
