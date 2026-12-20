import Quill from 'quill';
import { useEffect, useRef } from 'react';
import type { ReactNode } from 'react';
import type { Delta } from '../../lib/types';

interface QuillEditorProps {
  initialContent: Delta;
  readOnly?: boolean;
  hideToolbar?: boolean;
  onReady: (quill: Quill | null) => void;
  onLocalChange?: () => void;
  onSelectionChange?: (range: { index: number; length: number } | null) => void;
  children?: ReactNode;
  className?: string;
}

const TOOLBAR = [
  [{ header: [1, 2, 3, false] }],
  ['bold', 'italic', 'underline', 'strike'],
  [{ list: 'ordered' }, { list: 'bullet' }],
  ['blockquote', 'code-block'],
  ['link'],
  ['clean'],
];

export function QuillEditor({
  initialContent,
  readOnly = false,
  hideToolbar = false,
  onReady,
  onLocalChange,
  onSelectionChange,
  children,
  className = '',
}: QuillEditorProps) {
  const hostRef = useRef<HTMLDivElement | null>(null);
  const quillRef = useRef<Quill | null>(null);
  const onReadyRef = useRef(onReady);
  const onLocalChangeRef = useRef(onLocalChange);
  const onSelectionRef = useRef(onSelectionChange);
  const initialContentRef = useRef(initialContent);

  onReadyRef.current = onReady;
  onLocalChangeRef.current = onLocalChange;
  onSelectionRef.current = onSelectionChange;

  useEffect(() => {
    const host = hostRef.current;
    if (!host) {
      return;
    }
    const element = document.createElement('div');
    host.appendChild(element);

    const quill = new Quill(element, {
      theme: 'snow',
      placeholder: 'Start writing…',
      modules: { toolbar: TOOLBAR, history: { userOnly: true } },
    });
    quill.setContents((initialContentRef.current.length > 0 ? initialContentRef.current : [{ insert: '\n' }]) as never, 'api');
    quill.enable(!readOnly);
    quillRef.current = quill;
    onReadyRef.current(quill);

    const handleTextChange = (_delta: unknown, _old: unknown, source: string) => {
      if (source === 'user') {
        onLocalChangeRef.current?.();
      }
    };
    const handleSelection = (range: { index: number; length: number } | null) => {
      onSelectionRef.current?.(range);
    };
    quill.on('text-change', handleTextChange);
    quill.on('selection-change', handleSelection);

    return () => {
      quill.off('text-change', handleTextChange);
      quill.off('selection-change', handleSelection);
      quillRef.current = null;
      onReadyRef.current(null);
      // Quill inserts a sibling toolbar. Remove it on StrictMode remount too.
      host.replaceChildren();
    };
    // The editor instance is intentionally created once per mount. Content is
    // updated through the collaborative session, not through React props.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  useEffect(() => {
    const quill = quillRef.current;
    if (!quill) {
      return;
    }
    quill.enable(!readOnly);
  }, [readOnly]);

  return (
    <div className={`editor-shell relative ${readOnly ? 'editor-readonly' : ''} ${hideToolbar ? 'hide-toolbar' : ''} ${className}`}>
      <div ref={hostRef} />
      {children}
    </div>
  );
}
