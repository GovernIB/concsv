import { useTranslation } from 'react-i18next';
import type { MenuEntry } from 'reactlib';
import { useConcsvContext } from '../components/ConcsvContext';
import { filtrarEntradesMenu, type MenuEntryAmbPantalla } from '../util/pantalles';
import { icons } from '../util/icons';

/**
 * Entrades del menú lateral que el rol actual pot obrir. És l'única declaració del menú: la fan
 * servir l'aplicació (App.tsx) i el mapa del lloc (pages/Sitemap.tsx), de manera que una pantalla
 * nova apareix als dos llocs.
 */
export const useMenuEntries = (): MenuEntry[] => {
    const { t } = useTranslation();
    const { currentRole } = useConcsvContext();
    // La pantalla de cada entrada determina a quins rols es mostra (veure PANTALLA_ROLS a
    // util/pantalles.ts): el menú i les guardes de ruta surten de la mateixa declaració.
    const menuEntries: MenuEntryAmbPantalla[] = [
        { id: 'home', title: t('app.menu.home'), to: 'home', icon: icons.inici, pantalla: 'home' },
        { id: 'entitats', title: t('app.menu.entitats'), to: 'entitat', icon: icons.entitat, pantalla: 'entitat' },
        { id: 'avisos', title: t('app.menu.avisos'), to: 'avis', icon: icons.avis, pantalla: 'avis' },
        {
            id: 'documentsExclosos',
            title: t('app.menu.documentsExclosos'),
            to: 'documentExclos',
            icon: icons.documentExclos,
            pantalla: 'documentExclos',
        },
        { id: 'propietats', title: t('app.menu.propietats'), to: 'propietat', icon: icons.propietat, pantalla: 'propietat' },
        {
            id: 'integracions',
            title: t('app.menu.integracions'),
            to: 'integracio',
            icon: icons.integracio,
            pantalla: 'integracio',
        },
        {
            id: 'cacheDocuments',
            title: t('app.menu.cacheDocuments'),
            to: 'cacheDocument',
            icon: icons.cacheDocument,
            pantalla: 'cacheDocument',
        },
        {
            id: 'execucionsMassives',
            title: t('app.menu.execucionsMassives'),
            to: 'execucioMassiva',
            icon: icons.execucioMassiva,
            pantalla: 'execucioMassiva',
        },
    ];
    return filtrarEntradesMenu(menuEntries, currentRole);
};
