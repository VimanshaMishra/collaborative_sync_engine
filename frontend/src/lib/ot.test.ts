import { describe, expect, it } from 'vitest';
import {
  applyChange,
  diffDocs,
  docLength,
  docText,
  isNoOp,
  transform,
} from './ot';
import type { Delta, DeltaOp } from './types';

function document(text: string): Delta {
  return [{ insert: text }];
}

function apply(base: Delta, change: Delta): string {
  return docText(applyChange(base, change));
}

function retain(position: number): DeltaOp | null {
  return position > 0 ? { retain: position } : null;
}

describe('client-side operational transformation', () => {
  it('orders concurrent inserts by client id, matching the server', () => {
    const base = document('xyz\n');
    const a: Delta = [{ insert: 'A' }];
    const b: Delta = [{ insert: 'B' }];

    const result = transform(a, b, 'client-a', 'client-b', docLength(base));

    expect(apply(applyChange(base, b), result.aPrime)).toBe('ABxyz\n');
    expect(apply(applyChange(base, a), result.bPrime)).toBe('ABxyz\n');
  });

  it('converges for concurrent insert and delete', () => {
    const base = document('hello world\n');
    const insert: Delta = [{ retain: 5 }, { insert: ' there' }];
    const remove: Delta = [{ retain: 6 }, { delete: 5 }];

    const result = transform(insert, remove, 'alice', 'bob', docLength(base));

    const viaInsert = apply(applyChange(base, insert), result.bPrime);
    const viaDelete = apply(applyChange(base, remove), result.aPrime);
    expect(viaInsert).toBe(viaDelete);
    expect(viaInsert).toBe('hello there \n');
  });

  it('merges concurrent formatting and resolves conflicts deterministically', () => {
    const base = document('text\n');
    const bold: Delta = [{ retain: 4, attributes: { bold: true } }];
    const italic: Delta = [{ retain: 4, attributes: { italic: true } }];

    const merged = transform(bold, italic, 'alice', 'bob', docLength(base));
    expect(applyChange(applyChange(base, italic), merged.aPrime)[0]).toMatchObject({ attributes: { bold: true, italic: true } });
    expect(applyChange(applyChange(base, bold), merged.bPrime)[0]).toMatchObject({ attributes: { bold: true, italic: true } });

    const boldOn: Delta = [{ retain: 4, attributes: { bold: true } }];
    const boldOff: Delta = [{ retain: 4, attributes: { bold: false } }];
    const conflict = transform(boldOn, boldOff, 'z', 'a', docLength(base));
    // The later writer wins even when the first client has a larger id.
    expect(isNoOp(conflict.aPrime)).toBe(true);
    expect(conflict.bPrime[0]).toMatchObject({ attributes: { bold: false } });
  });

  it('converges on randomized concurrent changes', () => {
    let seed = 7;
    const random = () => {
      seed = (seed * 1_103_515_245 + 12_345) & 0x7fffffff;
      return seed / 0x7fffffff;
    };
    const baseText = '0123456789abcdef\n';
    const base = document(baseText);
    const length = docLength(base);

    for (let iteration = 0; iteration < 300; iteration++) {
      const makeChange = (): Delta => {
        const ops: DeltaOp[] = [];
        const insertAt = Math.floor(random() * (length + 1));
        const deleteAt = Math.floor(random() * length);
        const deleteLength = 1 + Math.floor(random() * Math.min(3, length - deleteAt));
        const insert = random().toString(36).slice(2, 3 + Math.floor(random() * 3));
        const deleteFirst = random() > 0.5;

        const parts = deleteFirst
          ? [
              { at: deleteAt, op: { delete: deleteLength } as DeltaOp, kind: 'delete' },
              { at: insertAt, op: { insert } as DeltaOp, kind: 'insert' },
            ]
          : [
              { at: insertAt, op: { insert } as DeltaOp, kind: 'insert' },
              { at: deleteAt, op: { delete: deleteLength } as DeltaOp, kind: 'delete' },
            ];
        parts.sort((left, right) => left.at - right.at);

        let cursor = 0;
        for (const part of parts) {
          if (part.at < cursor) {
            continue;
          }
          const gap = retain(part.at - cursor);
          if (gap) ops.push(gap);
          ops.push(part.op);
          cursor = part.kind === 'delete' ? part.at + deleteLength : part.at;
        }
        if (cursor < length) {
          ops.push({ retain: length - cursor });
        }
        return ops;
      };

      const a = makeChange();
      const b = makeChange();
      const result = transform(a, b, 'client-a', 'client-b', length);

      const viaA = apply(applyChange(base, a), result.bPrime);
      const viaB = apply(applyChange(base, b), result.aPrime);
      expect(viaA, `iteration ${iteration}`).toBe(viaB);
    }
  });
});

describe('document diffing', () => {
  it('produces a change that turns the previous document into the next one', () => {
    const previous = document('hello world\n');
    const next: Delta = [{ insert: 'hello brave world\n' }];

    const change = diffDocs(previous, next);

    expect(apply(previous, change)).toBe('hello brave world\n');
    expect(isNoOp(change)).toBe(false);
  });

  it('returns a no-op for identical documents', () => {
    const previous = document('same\n');
    expect(isNoOp(diffDocs(previous, previous))).toBe(true);
  });

  it('preserves formatting outside the edited range', () => {
    const previous: Delta = [
      { insert: 'Bold', attributes: { bold: true } },
      { insert: ' and plain\n' },
    ];
    const next: Delta = [
      { insert: 'Bold', attributes: { bold: true } },
      { insert: ' and very plain\n' },
    ];

    const change = diffDocs(previous, next);

    expect(applyChange(previous, change)).toEqual(next);
  });

  it('detects formatting-only edits', () => {
    const previous = document('format me\n');
    const next: Delta = [{ insert: 'format me\n', attributes: { italic: true } }];

    const change = diffDocs(previous, next);

    expect(change).toEqual([{retain: 10, attributes: {italic: true}}]);
    expect(diffDocs(next, previous)).toEqual([{retain: 10, attributes: {italic: null}}]);
    expect(applyChange(previous, change)).toEqual(next);
  });
});
