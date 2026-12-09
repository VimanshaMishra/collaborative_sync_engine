import type { Attributes, Delta, DeltaOp } from './types';

/**
 * Browser-side operational transformation.
 *
 * This is a direct port of the Java engine in `com.collab.ot` so the browser
 * and the server make identical tie-break and formatting decisions. It is pure
 * TypeScript with no Quill dependency, which makes it unit-testable in Node.
 */

interface RichChar {
  ch: string;
  attributes: Attributes;
}

export interface TransformResult {
  aPrime: Delta;
  bPrime: Delta;
}

/* ------------------------------- primitives ------------------------------- */

export function attrsEqual(a: Attributes | undefined, b: Attributes | undefined): boolean {
  return canonical(a) === canonical(b);
}

function canonical(attributes: Attributes | undefined): string {
  if (!attributes) {
    return '{}';
  }
  const keys = Object.keys(attributes).sort();
  return JSON.stringify(keys.map((key) => [key, attributes[key]]));
}

function nonEmpty(attributes: Attributes | undefined): Attributes | undefined {
  if (!attributes) {
    return undefined;
  }
  return Object.keys(attributes).length === 0 ? undefined : attributes;
}

export function normalize(ops: Delta): Delta {
  const result: DeltaOp[] = [];
  for (const op of ops) {
    if ('insert' in op && op.insert.length === 0) {
      continue;
    }
    if ('retain' in op && op.retain <= 0) {
      continue;
    }
    if ('delete' in op && op.delete <= 0) {
      continue;
    }
    const previous = result[result.length - 1];
    if (previous && kind(previous) === kind(op)) {
      if ('insert' in previous && 'insert' in op && attrsEqual(previous.attributes, op.attributes)) {
        previous.insert += op.insert;
        continue;
      }
      if ('retain' in previous && 'retain' in op && attrsEqual(previous.attributes, op.attributes)) {
        previous.retain += op.retain;
        continue;
      }
      if ('delete' in previous && 'delete' in op) {
        previous.delete += op.delete;
        continue;
      }
    }
    if ('delete' in op) {
      result.push({ delete: op.delete });
    } else {
      result.push({ ...op, attributes: nonEmpty(op.attributes) } as DeltaOp);
    }
  }
  return result;
}

function kind(op: DeltaOp): 'insert' | 'retain' | 'delete' {
  if ('insert' in op) return 'insert';
  if ('retain' in op) return 'retain';
  return 'delete';
}

export function baseLength(delta: Delta): number {
  return delta.reduce((total, op) => total + ('insert' in op ? 0 : 'retain' in op ? op.retain : op.delete), 0);
}

export function targetLength(delta: Delta): number {
  return delta.reduce((total, op) => total + ('delete' in op ? 0 : 'insert' in op ? op.insert.length : op.retain), 0);
}

export function isNoOp(delta: Delta): boolean {
  return delta.every((op) => 'retain' in op && !op.attributes);
}

export function padTo(delta: Delta, documentLength: number): Delta {
  const consumed = baseLength(delta);
  if (consumed > documentLength) {
    throw new Error(`Operation base length ${consumed} exceeds document length ${documentLength}`);
  }
  if (consumed === documentLength) {
    return delta;
  }
  return normalize([...delta, { retain: documentLength - consumed }]);
}

/** Quill does not need trailing plain retains; strip them before applying. */
export function trimTrailingRetain(delta: Delta): Delta {
  const ops = [...delta];
  while (ops.length > 0) {
    const last = ops[ops.length - 1];
    if ('retain' in last && !last.attributes) {
      ops.pop();
    } else {
      break;
    }
  }
  return ops;
}

/* ------------------------------ transformation ----------------------------- */

export function transform(
  a: Delta,
  b: Delta,
  aClientId: string | null,
  bClientId: string | null,
  baseDocumentLength: number,
): TransformResult {
  const paddedA = padTo(a, baseDocumentLength);
  const paddedB = padTo(b, baseDocumentLength);

  let ai = 0;
  let bi = 0;
  let aOffset = 0;
  let bOffset = 0;
  const aPrime: DeltaOp[] = [];
  const bPrime: DeltaOp[] = [];

  while (ai < paddedA.length || bi < paddedB.length) {
    if (ai >= paddedA.length) {
      bPrime.push(paddedB[bi]);
      bi++;
      continue;
    }
    if (bi >= paddedB.length) {
      aPrime.push(paddedA[ai]);
      ai++;
      continue;
    }

    const aOp = paddedA[ai];
    const bOp = paddedB[bi];

    if ('insert' in aOp && 'insert' in bOp) {
      if (insertAFirst(aClientId, bClientId)) {
        aPrime.push(aOp);
        bPrime.push({ retain: aOp.insert.length });
        ai++;
      } else {
        bPrime.push(bOp);
        aPrime.push({ retain: bOp.insert.length });
        bi++;
      }
      continue;
    }
    if ('insert' in aOp) {
      aPrime.push(aOp);
      bPrime.push({ retain: aOp.insert.length });
      ai++;
      continue;
    }
    if ('insert' in bOp) {
      bPrime.push(bOp);
      aPrime.push({ retain: bOp.insert.length });
      bi++;
      continue;
    }

    const aLen = 'retain' in aOp ? aOp.retain : aOp.delete;
    const bLen = 'retain' in bOp ? bOp.retain : bOp.delete;
    const aRemaining = aLen - aOffset;
    const bRemaining = bLen - bOffset;
    const consumed = Math.min(aRemaining, bRemaining);

    if ('delete' in aOp && 'delete' in bOp) {
      // Both delete the same characters.
    } else if ('delete' in aOp) {
      aPrime.push({ delete: consumed });
    } else if ('delete' in bOp) {
      bPrime.push({ delete: consumed });
    } else {
      const merged = mergeRetainAttributes(
        aOp.attributes ?? {},
        bOp.attributes ?? {},
        aClientId,
        bClientId,
      );
      aPrime.push({ retain: consumed, attributes: nonEmpty(merged) });
      bPrime.push({ retain: consumed, attributes: nonEmpty(merged) });
    }

    aOffset += consumed;
    bOffset += consumed;
    if (aOffset === aLen) {
      ai++;
      aOffset = 0;
    }
    if (bOffset === bLen) {
      bi++;
      bOffset = 0;
    }
  }

  return {
    aPrime: padTo(normalize(aPrime), targetLength(paddedB)),
    bPrime: padTo(normalize(bPrime), targetLength(paddedA)),
  };
}

function insertAFirst(aClientId: string | null, bClientId: string | null): boolean {
  if (aClientId === null) return false;
  if (bClientId === null) return true;
  return aClientId <= bClientId;
}

function mergeRetainAttributes(
  aAttributes: Attributes,
  bAttributes: Attributes,
  aClientId: string | null,
  bClientId: string | null,
): Attributes {
  if (Object.keys(aAttributes).length === 0 && Object.keys(bAttributes).length === 0) {
    return {};
  }
  const aWinsConflicts =
    aClientId === null || (bClientId !== null && aClientId > bClientId);
  const merged: Attributes = { ...aAttributes };
  for (const [key, value] of Object.entries(bAttributes)) {
    if (!(key in merged)) {
      merged[key] = value;
    } else if (JSON.stringify(merged[key]) !== JSON.stringify(value) && !aWinsConflicts) {
      merged[key] = value;
    }
  }
  return merged;
}

/* --------------------------- documents and diffs --------------------------- */

function expand(delta: Delta): RichChar[] {
  const chars: RichChar[] = [];
  for (const op of delta) {
    if ('insert' in op) {
      for (let i = 0; i < op.insert.length; i++) {
        chars.push({ ch: op.insert[i], attributes: { ...(op.attributes ?? {}) } });
      }
    }
  }
  return chars;
}

function collapse(chars: RichChar[]): Delta {
  const ops: DeltaOp[] = [];
  let text = '';
  let current: Attributes | undefined;

  const flush = () => {
    if (text.length > 0) {
      ops.push({ insert: text, attributes: current });
      text = '';
    }
  };

  for (const character of chars) {
    const attrs = nonEmpty(character.attributes);
    if (text.length > 0 && !attrsEqual(current, attrs)) {
      flush();
    }
    current = attrs;
    text += character.ch;
  }
  flush();
  return normalize(ops);
}

export function docText(delta: Delta): string {
  return expand(delta).map((character) => character.ch).join('');
}

export function docLength(delta: Delta): number {
  return expand(delta).length;
}

/** Applies a change delta to a document delta, returning the new document. */
export function applyChange(document: Delta, change: Delta): Delta {
  const chars = expand(document);
  let position = 0;

  for (const op of change) {
    if ('insert' in op) {
      const inserted = expand([op]);
      chars.splice(position, 0, ...inserted);
      position += inserted.length;
    } else if ('delete' in op) {
      chars.splice(position, op.delete);
    } else {
      if (op.attributes) {
        for (let i = 0; i < op.retain && position + i < chars.length; i++) {
          const target = chars[position + i];
          for (const [key, value] of Object.entries(op.attributes)) {
            if (value === null) {
              delete target.attributes[key];
            } else {
              target.attributes[key] = value;
            }
          }
        }
      }
      position += op.retain;
    }
  }
  return collapse(chars);
}

/**
 * Computes a change delta from `previous` to `next` using a common prefix and
 * suffix. It is intentionally not minimal in the middle (it deletes and
 * reinserts the changed range) but it is always correct, preserves formatting
 * outside the edited range, and is cheap for human-sized edits.
 */
export function diffDocs(previous: Delta, next: Delta): Delta {
  const oldChars = expand(previous);
  const newChars = expand(next);

  let prefix = 0;
  const maxPrefix = Math.min(oldChars.length, newChars.length);
  while (prefix < maxPrefix && sameChar(oldChars[prefix], newChars[prefix])) {
    prefix++;
  }

  let suffix = 0;
  const maxSuffix = Math.min(oldChars.length - prefix, newChars.length - prefix);
  while (
    suffix < maxSuffix &&
    sameChar(oldChars[oldChars.length - 1 - suffix], newChars[newChars.length - 1 - suffix])
  ) {
    suffix++;
  }

  const oldMiddle = oldChars.slice(prefix, oldChars.length - suffix);
  const newMiddle = newChars.slice(prefix, newChars.length - suffix);

  const ops: DeltaOp[] = [];
  if (prefix > 0) {
    ops.push({ retain: prefix });
  }
  if (oldMiddle.length > 0) {
    ops.push({ delete: oldMiddle.length });
  }
  if (newMiddle.length > 0) {
    const inserted = collapse(newMiddle);
    ops.push(...inserted);
  }
  if (suffix > 0) {
    ops.push({ retain: suffix });
  }
  return normalize(ops);
}

function sameChar(a: RichChar, b: RichChar): boolean {
  return a.ch === b.ch && attrsEqual(a.attributes, b.attributes);
}

/** Converts a plain string to a document delta ending with a newline. */
export function plainDocument(text: string): Delta {
  const value = text.length === 0 ? '\n' : text.endsWith('\n') ? text : `${text}\n`;
  return [{ insert: value }];
}
