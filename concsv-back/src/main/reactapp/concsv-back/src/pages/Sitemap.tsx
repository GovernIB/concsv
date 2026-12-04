import React from 'react';
import { Link as RouterLink, useLocation } from 'react-router-dom';
import { Divider, Icon, Link, List, ListItem, Typography } from '@mui/material';
import { useTranslation } from 'react-i18next';
import { GridPage, type MenuEntry } from 'reactlib';
import ScreenFrame from '../components/ScreenFrame';
import { useMenuEntries } from '../hooks/useMenuEntries';
import { icons } from '../util/icons';

// Una entrada és visible si té destí propi o algun descendent visible.
const hasContent = (entry: MenuEntry): boolean => !!entry.to || !!entry.children?.some(hasContent);

const rutaAbsoluta = (to: string): string => (to.startsWith('/') ? to : '/' + to);

const SitemapItem: React.FC<MenuEntry> = ({ icon, title, to, children }) => {
    const { pathname } = useLocation();
    const href = to ? rutaAbsoluta(to) : undefined;
    const visibleChildren = children?.filter(hasContent) ?? [];
    const iconEl = icon ? (
        <Icon aria-hidden="true" sx={{ mr: 1 }}>
            {icon}
        </Icon>
    ) : null;

    return (
        <ListItem disablePadding sx={{ display: 'block' }}>
            {href ? (
                <Link
                    component={RouterLink}
                    to={href}
                    display="flex"
                    alignItems="center"
                    underline="hover"
                    aria-current={pathname === href ? 'page' : undefined}
                    sx={{ py: 0.5 }}
                >
                    {iconEl}
                    {title}
                </Link>
            ) : (
                <Typography component="span" display="flex" alignItems="center" fontWeight={600} sx={{ py: 0.5 }}>
                    {iconEl}
                    {title}
                </Typography>
            )}
            {visibleChildren.length > 0 && (
                <List disablePadding sx={{ pl: 3 }}>
                    {visibleChildren.map((item) => (
                        <SitemapItem key={item.id} {...item} />
                    ))}
                </List>
            )}
        </ListItem>
    );
};

const Sitemap: React.FC = () => {
    const { t } = useTranslation();
    const menuEntries = useMenuEntries();

    const sitemap: MenuEntry[] = [
        ...menuEntries,
        // Pantalles que no són al menú lateral.
        { id: 'accessibilitat', title: t('page.accesibilitat.title'), icon: icons.accessibilitat, to: '/accessibilitat' },
    ];

    return (
        <GridPage>
            <ScreenFrame icon={icons.mapaWeb} title={t('page.sitemap.title')}>
                <Typography variant="body1" color="text.secondary">
                    {t('page.sitemap.subtitle')}
                </Typography>

                <Divider />

                <nav aria-label={t('page.sitemap.title')}>
                    <List disablePadding>
                        {sitemap.filter(hasContent).map((entry) => (
                            <SitemapItem key={entry.id} {...entry} />
                        ))}
                    </List>
                </nav>
            </ScreenFrame>
        </GridPage>
    );
};

export default Sitemap;
