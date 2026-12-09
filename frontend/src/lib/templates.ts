import type { Delta } from './types';

export interface Template {
  id: string;
  name: string;
  description: string;
  title: string;
  content: Delta;
}

export const TEMPLATES: Template[] = [
  {
    id: 'blank',
    name: 'Blank document',
    description: 'Start from an empty page.',
    title: 'Untitled document',
    content: [{ insert: '\n' }],
  },
  {
    id: 'meeting',
    name: 'Meeting notes',
    description: 'Agenda, notes, decisions, and action items.',
    title: 'Meeting notes',
    content: [
      { insert: 'Meeting notes\n', attributes: { header: 1, bold: true } },
      { insert: 'Date: ' },
      { insert: new Date().toLocaleDateString() },
      { insert: '\nAttendees: \n\n' },
      { insert: 'Agenda\n', attributes: { header: 2, bold: true } },
      { insert: '1. \n2. \n3. \n\n' },
      { insert: 'Notes\n', attributes: { header: 2, bold: true } },
      { insert: '\n\n' },
      { insert: 'Decisions\n', attributes: { header: 2, bold: true } },
      { insert: '\n\n' },
      { insert: 'Action items\n', attributes: { header: 2, bold: true } },
      { insert: '[] Owner — task (due date)\n' },
    ],
  },
  {
    id: 'brief',
    name: 'Project brief',
    description: 'Goals, scope, milestones, and risks.',
    title: 'Project brief',
    content: [
      { insert: 'Project brief\n', attributes: { header: 1, bold: true } },
      { insert: 'One-line summary of the project.\n\n' },
      { insert: 'Problem\n', attributes: { header: 2, bold: true } },
      { insert: 'What user problem are we solving, and why now?\n\n' },
      { insert: 'Goals\n', attributes: { header: 2, bold: true } },
      { insert: 'Measurable outcomes we want.\n\n' },
      { insert: 'Scope\n', attributes: { header: 2, bold: true } },
      { insert: 'In scope:\nOut of scope:\n\n' },
      { insert: 'Milestones\n', attributes: { header: 2, bold: true } },
      { insert: 'Milestone — date — owner\n\n' },
      { insert: 'Risks\n', attributes: { header: 2, bold: true } },
      { insert: 'Risk — likelihood — mitigation\n' },
    ],
  },
];
