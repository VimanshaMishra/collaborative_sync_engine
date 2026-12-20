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
      { insert: 'Meeting notes', attributes: { bold: true } },
      { insert: '\n', attributes: { header: 1 } },
      { insert: 'Date: ' },
      { insert: new Date().toLocaleDateString() },
      { insert: '\nAttendees: \n\n' },
      { insert: 'Agenda', attributes: { bold: true } },
      { insert: '\n', attributes: { header: 2 } },
      { insert: '1. \n2. \n3. \n\n' },
      { insert: 'Notes', attributes: { bold: true } },
      { insert: '\n', attributes: { header: 2 } },
      { insert: '\n\n' },
      { insert: 'Decisions', attributes: { bold: true } },
      { insert: '\n', attributes: { header: 2 } },
      { insert: '\n\n' },
      { insert: 'Action items', attributes: { bold: true } },
      { insert: '\n', attributes: { header: 2 } },
      { insert: '[] Owner — task (due date)\n' },
    ],
  },
  {
    id: 'brief',
    name: 'Project brief',
    description: 'Goals, scope, milestones, and risks.',
    title: 'Project brief',
    content: [
      { insert: 'Project brief', attributes: { bold: true } },
      { insert: '\n', attributes: { header: 1 } },
      { insert: 'One-line summary of the project.\n\n' },
      { insert: 'Problem', attributes: { bold: true } },
      { insert: '\n', attributes: { header: 2 } },
      { insert: 'What user problem are we solving, and why now?\n\n' },
      { insert: 'Goals', attributes: { bold: true } },
      { insert: '\n', attributes: { header: 2 } },
      { insert: 'Measurable outcomes we want.\n\n' },
      { insert: 'Scope', attributes: { bold: true } },
      { insert: '\n', attributes: { header: 2 } },
      { insert: 'In scope:\nOut of scope:\n\n' },
      { insert: 'Milestones', attributes: { bold: true } },
      { insert: '\n', attributes: { header: 2 } },
      { insert: 'Milestone — date — owner\n\n' },
      { insert: 'Risks', attributes: { bold: true } },
      { insert: '\n', attributes: { header: 2 } },
      { insert: 'Risk — likelihood — mitigation\n' },
    ],
  },
];
