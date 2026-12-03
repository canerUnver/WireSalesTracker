import { StrictMode } from 'react';
import { createRoot } from 'react-dom/client';
import { BrowserRouter } from 'react-router-dom';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import App from './App.jsx';
import { AuthProvider } from './lib/auth.jsx';
import { ToastProvider } from './components/ui.jsx';
import './styles/tokens.css';
import './styles/app.css';
import './styles/lists.css';
import './styles/charts.css';
import './styles/today.css';

// Reads are retried once on network errors only; writes are never retried automatically.
const queryClient = new QueryClient({
  defaultOptions: {
    queries: { retry: (n, e) => n < 1 && e?.code === 'NETWORK', refetchOnWindowFocus: false, staleTime: 15000 },
    mutations: { retry: false },
  },
});

createRoot(document.getElementById('root')).render(
  <StrictMode>
    <BrowserRouter>
      <QueryClientProvider client={queryClient}>
        <AuthProvider>
          <ToastProvider>
            <App />
          </ToastProvider>
        </AuthProvider>
      </QueryClientProvider>
    </BrowserRouter>
  </StrictMode>,
);
