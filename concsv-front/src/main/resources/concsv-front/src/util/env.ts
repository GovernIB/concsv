import { envVar } from '@programari-limit/base-react';

/** Valors de compilació de les variables; els de `window.__RUNTIME_CONFIG__` (/sysenv) tenen prioritat. */
export const envVars = {
    VITE_API_URL: import.meta.env.VITE_API_URL,
    VITE_API_BASE_URL: import.meta.env.VITE_API_BASE_URL,
    VITE_API_SUFFIX: import.meta.env.VITE_API_SUFFIX,
    VITE_PREVIEW_ENABLED: import.meta.env.VITE_PREVIEW_ENABLED,
    VITE_RECAPTCHA_ENABLED: import.meta.env.VITE_RECAPTCHA_ENABLED,
    VITE_RECAPTCHA_SITE_KEY: import.meta.env.VITE_RECAPTCHA_SITE_KEY,
}

/**
 * URL de l'API del front. Si `VITE_API_URL` (propietat `es.caib.concsv.front.api.url`) és buida, s'usa el
 * mateix host de la pàgina (`/concsvfront/api`): així el front no depèn d'un altre host (ticket 106019309).
 * Tots els accessos a l'API l'han de fer servir, també els que no passen per `ResourceApiProvider`.
 */
export const getApiUrl = (): string => {
    const envApiUrl = envVar('VITE_API_URL', envVars);
    if (envApiUrl) {
        return envApiUrl;
    }
    const envApiBaseUrl = envVar('VITE_API_BASE_URL', envVars);
    const envApiSuffix = envVar('VITE_API_SUFFIX', envVars) ?? '/api';
    if (envApiBaseUrl) {
        return envApiBaseUrl + envApiSuffix;
    }
    return window.location.origin + import.meta.env.BASE_URL.replace(/\/$/, '') + envApiSuffix;
}
