import { StrictMode } from 'react';
import { createRoot } from 'react-dom/client';
import 'quill/dist/quill.snow.css';
import './index.css';
import { Root } from './App';

createRoot(document.getElementById('root')!).render(
  <StrictMode>
    <Root />
  </StrictMode>,
);
