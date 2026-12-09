import type Quill from 'quill';
import { useEffect } from 'react';
import type { CursorState } from '../../lib/types';

interface CursorOverlayProps {
  quill: Quill | null;
  cursors: CursorState[];
  selfSessionId: string | null;
}

/**
 * Renders remote carets and selection highlights directly inside the Quill
 * scrolling element. Quill's `getBounds` coordinates are relative to that
 * element, so carets scroll naturally with the content.
 */
export function CursorOverlay({ quill, cursors, selfSessionId }: CursorOverlayProps) {
  useEffect(() => {
    if (!quill) {
      return;
    }
    const root = quill.root;
    if (window.getComputedStyle(root).position === 'static') {
      root.style.position = 'relative';
    }

    const overlay = document.createElement('div');
    overlay.className = 'caret-overlay';
    overlay.style.position = 'absolute';
    overlay.style.top = '0';
    overlay.style.left = '0';
    overlay.style.width = '100%';
    overlay.style.height = '0';
    overlay.style.pointerEvents = 'none';
    overlay.style.zIndex = '5';
    root.appendChild(overlay);

    const visible = cursors.filter((cursor) => cursor.sessionId !== selfSessionId);

    const render = () => {
      overlay.innerHTML = '';
      const maxIndex = Math.max(0, quill.getLength() - 1);
      for (const cursor of visible) {
        const index = Math.min(Math.max(0, cursor.index), maxIndex);
        let bounds: { left: number; top: number; height: number; width: number } | null;
        try {
          bounds = quill.getBounds(index, Math.min(cursor.length, maxIndex - index));
        } catch {
          continue;
        }
        if (!bounds || !Number.isFinite(bounds.top)) {
          continue;
        }

        if (cursor.length > 0 && bounds.width > 0) {
          const highlight = document.createElement('div');
          highlight.className = 'remote-caret';
          highlight.style.left = `${bounds.left}px`;
          highlight.style.top = `${bounds.top}px`;
          highlight.style.height = `${bounds.height}px`;
          highlight.style.width = `${bounds.width}px`;
          highlight.style.backgroundColor = cursor.avatarColor;
          highlight.style.opacity = '0.18';
          highlight.style.borderRadius = '2px';
          overlay.appendChild(highlight);
        }

        const caret = document.createElement('div');
        caret.className = 'remote-caret';
        caret.style.left = `${bounds.left}px`;
        caret.style.top = `${bounds.top}px`;
        caret.style.height = `${bounds.height}px`;
        caret.style.backgroundColor = cursor.avatarColor;

        const label = document.createElement('span');
        label.className = 'remote-caret-label';
        label.style.backgroundColor = cursor.avatarColor;
        label.textContent = cursor.displayName;
        caret.appendChild(label);
        overlay.appendChild(caret);
      }
    };

    render();
    const onScroll = () => render();
    const onResize = () => render();
    root.addEventListener('scroll', onScroll, { passive: true });
    window.addEventListener('resize', onResize);
    quill.on('text-change', render);

    return () => {
      root.removeEventListener('scroll', onScroll);
      window.removeEventListener('resize', onResize);
      quill.off('text-change', render);
      overlay.remove();
    };
  }, [quill, cursors, selfSessionId]);

  return null;
}
