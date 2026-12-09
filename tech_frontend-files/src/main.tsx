import { StrictMode } from 'react';
import { createRoot } from 'react-dom/client';
import App from './App.tsx';
import './index.css';
import { GoogleOAuthProvider } from '@react-oauth/google';
import ErrorBoundary from './components/ErrorBoundary.tsx';

// Automatically normalize direct paths like /spicyfood or /customer-menu?table=T01 to /#/spicyfood
if (window.location.pathname && window.location.pathname !== '/' && !window.location.hash) {
  const cleanPath = window.location.pathname.replace(/^\/+/, '');
  window.location.replace(`${window.location.origin}/#/${cleanPath}${window.location.search}`);
}

createRoot(document.getElementById('root')!).render(
  <StrictMode>
    <ErrorBoundary>
      <GoogleOAuthProvider clientId="600716895881-bjunr7bllqd3ccgmnmfmub46cfu0q8ug.apps.googleusercontent.com">
        <App />
      </GoogleOAuthProvider>
    </ErrorBoundary>
  </StrictMode>,
);
