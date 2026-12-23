import { createRoot } from 'react-dom/client';
import { App } from './App';
import '../styles/tailwind.css';

const container = document.getElementById('root');
if (!container) throw new Error('TabPilot options root element is missing.');

createRoot(container).render(<App />);
