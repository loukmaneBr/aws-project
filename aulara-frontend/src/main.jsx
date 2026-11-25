import { StrictMode } from 'react';
import { createRoot } from 'react-dom/client';
import { BrowserRouter } from 'react-router-dom';
import App from './App';
import { ErrorBoundary } from '@/components/common/ErrorBoundary';
import { AuthProvider } from '@/context/AuthContext';
import { ColorSchemeProvider } from '@/context/ColorSchemeContext';
import { I18nProvider } from '@/context/I18nContext';
import { TenantProvider } from '@/context/TenantContext';
import { ToastProvider } from '@/context/ToastContext';
import './index.css';

/** Provider order matters: colour scheme, i18n and toasts are UI-level; tenant reads auth, which talks to the backend. */
createRoot(document.getElementById('root')).render(
  <StrictMode>
    <ColorSchemeProvider>
      <ErrorBoundary>
        <BrowserRouter>
          <I18nProvider>
            <ToastProvider>
              <AuthProvider>
                <TenantProvider>
                  <App />
                </TenantProvider>
              </AuthProvider>
            </ToastProvider>
          </I18nProvider>
        </BrowserRouter>
      </ErrorBoundary>
    </ColorSchemeProvider>
  </StrictMode>,
);
