import React from 'react';
import ReactDOM from 'react-dom/client';
import { BrowserRouter } from 'react-router-dom';
import { ThemeProvider } from '@emotion/react';
import { CssBaseline } from '@mui/material';
import theme from './theme';
import App from './App.tsx';
import { ResourceApiProvider } from '@programari-limit/base-react';
import { getApiUrl } from './util/env';

ReactDOM.createRoot(document.getElementById('root')!).render(
    <React.StrictMode>
        <ResourceApiProvider apiUrl={getApiUrl()}>
        <ThemeProvider theme={theme}>
            <CssBaseline />
            <BrowserRouter basename={import.meta.env.BASE_URL}>
                <App />
            </BrowserRouter>
            </ThemeProvider>
        </ResourceApiProvider>
    </React.StrictMode>,
)
