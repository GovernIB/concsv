import { createBrowserRouter } from 'react-router-dom';
import App from './App';
import ProtectedRoute from './components/ProtectedRoute';
import RutaInicial from './components/RutaInicial';
import Home from './pages/Home';
import NotFound from './pages/NotFound';
import EntitatGrid from './pages/entitat/EntitatGrid';
import AvisGrid from './pages/avis/AvisGrid';
import DocumentExclosGrid from './pages/documentExclos/DocumentExclosGrid';
import Propietats from './pages/propietats/Propietats';
import CacheDocument from './pages/cacheDocument/CacheDocument';
import Accesibilitat from './pages/Accesibilitat';
import Sitemap from './pages/Sitemap';
import IntegracioGrid from './pages/integracio/IntegracioGrid';
import ExecucioMassivaGrid from './pages/execucioMassiva/ExecucioMassivaGrid';

export const router = createBrowserRouter(
    [
        {
            path: '/',
            element: <App />,
            children: [
                {
                    index: true,
                    element: <RutaInicial />,
                },
                // El "handle" de cada ruta duu la clau de traducció del títol de la pestanya del
                // navegador (veure TitolPagina). Cada pantalla penja d'un ProtectedRoute que en
                // comprova el rol (veure PANTALLA_ROLS a util/pantalles.ts): una ruta nova ha
                // d'anar dins d'un d'aquests grups, o quedaria oberta a tots els rols.
                {
                    element: <ProtectedRoute pantalla="home" />,
                    children: [
                        {
                            path: 'home',
                            element: <Home />,
                            handle: { titol: 'app.menu.home' },
                        },
                    ],
                },
                {
                    element: <ProtectedRoute pantalla="entitat" />,
                    children: [
                        {
                            path: 'entitat',
                            element: <EntitatGrid />,
                            handle: { titol: 'page.entitats.grid.title' },
                        },
                    ],
                },
                {
                    element: <ProtectedRoute pantalla="avis" />,
                    children: [
                        {
                            path: 'avis',
                            element: <AvisGrid />,
                            handle: { titol: 'page.avisos.grid.title' },
                        },
                    ],
                },
                {
                    element: <ProtectedRoute pantalla="documentExclos" />,
                    children: [
                        {
                            path: 'documentExclos',
                            element: <DocumentExclosGrid />,
                            handle: { titol: 'page.documentsExclosos.grid.title' },
                        },
                    ],
                },
                {
                    element: <ProtectedRoute pantalla="propietat" />,
                    children: [
                        {
                            path: 'propietat',
                            element: <Propietats />,
                            handle: { titol: 'page.propietats.title' },
                        },
                    ],
                },
                {
                    element: <ProtectedRoute pantalla="integracio" />,
                    children: [
                        {
                            path: 'integracio',
                            element: <IntegracioGrid />,
                            handle: { titol: 'page.integracio.grid.title' },
                        },
                    ],
                },
                {
                    element: <ProtectedRoute pantalla="cacheDocument" />,
                    children: [
                        {
                            path: 'cacheDocument',
                            element: <CacheDocument />,
                            handle: { titol: 'page.cacheDocuments.title' },
                        },
                    ],
                },
                {
                    element: <ProtectedRoute pantalla="execucioMassiva" />,
                    children: [
                        {
                            path: 'execucioMassiva',
                            element: <ExecucioMassivaGrid />,
                            handle: { titol: 'page.execucionsMassives.grid.title' },
                        },
                    ],
                },
                {
                    path: 'sitemap',
                    element: <Sitemap />,
                    handle: { titol: 'page.sitemap.title' },
                },
                {
                    path: 'accessibilitat',
                    element: <Accesibilitat />,
                    handle: { titol: 'page.accesibilitat.title' },
                },
                // També és necessari perquè l'iframe de renovació silenciosa de sessió
                // (oidc-client-ts) munti App en navegar a "oidcSilentRenew".
                {
                    path: '*',
                    element: <NotFound />,
                    handle: { titol: 'page.notFound.message' },
                },
            ],
        },
    ],
    {
        basename: import.meta.env.BASE_URL,
    }
);
