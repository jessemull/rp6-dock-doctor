// The subset of Jest's API these tests use, on top of node:test, so the review scripts run with
// nothing but Node installed: `node --test .agents/review/scripts/*.test.js`.
const nodeTest = require('node:test');
const { AssertionError } = require('node:assert');
const util = require('node:util');

const ASYMMETRIC = Symbol('asymmetric');

const asymmetric = (label, predicate) => ({
  [ASYMMETRIC]: predicate,
  [util.inspect.custom]: () => label,
});

const isPlainObject = (value) =>
  value !== null &&
  typeof value === 'object' &&
  !Array.isArray(value) &&
  !Buffer.isBuffer(value) &&
  !(value instanceof RegExp);

// Values with no own keys to compare; node's deep equality knows their contents.
const isOpaque = (value) =>
  value instanceof Set || value instanceof Map || value instanceof Date;

const definedKeys = (value) =>
  Object.keys(value).filter((key) => value[key] !== undefined);

// Jest's toEqual: recursive, ignores properties whose value is undefined.
const equals = (actual, expected) => {
  if (expected && expected[ASYMMETRIC]) {
    return expected[ASYMMETRIC](actual);
  }
  if (isOpaque(expected) || isOpaque(actual)) {
    return util.isDeepStrictEqual(actual, expected);
  }
  if (Array.isArray(expected)) {
    return (
      Array.isArray(actual) &&
      actual.length === expected.length &&
      expected.every((item, index) => equals(actual[index], item))
    );
  }
  if (isPlainObject(expected)) {
    if (!isPlainObject(actual)) {
      return false;
    }
    const expectedKeys = definedKeys(expected);
    return (
      expectedKeys.length === definedKeys(actual).length &&
      expectedKeys.every((key) => equals(actual[key], expected[key]))
    );
  }
  return Object.is(actual, expected);
};

// Jest's toMatchObject: every expected property must match; extra actual properties are fine.
const matchesObject = (actual, expected) => {
  if (expected && expected[ASYMMETRIC]) {
    return expected[ASYMMETRIC](actual);
  }
  if (Array.isArray(expected)) {
    return (
      Array.isArray(actual) &&
      actual.length === expected.length &&
      expected.every((item, index) => matchesObject(actual[index], item))
    );
  }
  if (isPlainObject(expected)) {
    return (
      isPlainObject(actual) &&
      Object.keys(expected).every((key) =>
        matchesObject(actual[key], expected[key]),
      )
    );
  }
  return Object.is(actual, expected);
};

const fail = (matcher, actual, expected) => {
  throw new AssertionError({
    message: `expect(actual).${matcher}(expected)\n\nexpected: ${util.inspect(expected, { depth: 6 })}\nactual:   ${util.inspect(actual, { depth: 6 })}`,
    actual,
    expected,
    operator: matcher,
  });
};

const expect = (actual) => ({
  toBe: (expected) => Object.is(actual, expected) || fail('toBe', actual, expected),
  toEqual: (expected) => equals(actual, expected) || fail('toEqual', actual, expected),
  toMatchObject: (expected) =>
    matchesObject(actual, expected) || fail('toMatchObject', actual, expected),
  toContain: (expected) =>
    (typeof actual === 'string'
      ? actual.includes(expected)
      : Array.isArray(actual) && actual.some((item) => Object.is(item, expected))) ||
    fail('toContain', actual, expected),
  toMatch: (expected) =>
    (typeof actual === 'string' &&
      (expected instanceof RegExp ? expected.test(actual) : actual.includes(expected))) ||
    fail('toMatch', actual, expected),
  toBeNull: () => actual === null || fail('toBeNull', actual, null),
  toBeGreaterThan: (expected) =>
    actual > expected || fail('toBeGreaterThan', actual, expected),
  toBeGreaterThanOrEqual: (expected) =>
    actual >= expected || fail('toBeGreaterThanOrEqual', actual, expected),
  toThrow: (expected) => {
    let thrown = null;
    try {
      actual();
    } catch (error) {
      thrown = error;
    }
    if (thrown === null) {
      return fail('toThrow', 'no error thrown', expected);
    }
    const message = String(thrown && thrown.message);
    const ok =
      expected === undefined ||
      (expected instanceof RegExp ? expected.test(message) : message.includes(expected));
    return ok || fail('toThrow', message, expected);
  },
});

expect.objectContaining = (expected) =>
  asymmetric(`objectContaining(${util.inspect(expected)})`, (actual) =>
    matchesObject(actual, expected),
  );
expect.arrayContaining = (expected) =>
  asymmetric(
    `arrayContaining(${util.inspect(expected)})`,
    (actual) =>
      Array.isArray(actual) &&
      expected.every((item) => actual.some((candidate) => equals(candidate, item))),
  );

const withEach = (register) => {
  const wrapped = (name, body) => register(name, body);
  wrapped.each = (table) => (name, body) => {
    for (const row of table) {
      const args = Array.isArray(row) ? row : [row];
      register(util.format(name, ...args), () => body(...args));
    }
  };
  return wrapped;
};

module.exports = {
  afterEach: nodeTest.afterEach,
  beforeEach: nodeTest.beforeEach,
  describe: nodeTest.describe,
  expect,
  it: withEach(nodeTest.it),
};
