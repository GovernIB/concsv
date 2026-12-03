import React from 'react';
import StyledMuiFilter from '../../components/StyledMuiFilter';
import GridFormField from '../../components/GridFormField';
import * as builder from '../../util/springFilterUtils';

const CacheDocumentFilterForm: React.FC = () => (
    <>
        <GridFormField size={{ xs: 12, sm: 6, md: 3 }} name="carpeta" />
        <GridFormField size={{ xs: 12, sm: 6, md: 3 }} name="identificador" />
        <GridFormField size={{ xs: 12, sm: 6, md: 2 }} name="midaDes" />
        <GridFormField size={{ xs: 12, sm: 6, md: 2 }} name="midaFins" />
    </>
);

/** Valor d'un camp de mida (KB) en bytes, que és la unitat del llistat; res si el camp és buit. */
const enBytes = (kb?: number | string | null) => (kb == null || kb === '' ? undefined : Math.round(Number(kb) * 1024));

type CacheDocumentFiltre = { carpeta?: string; identificador?: string; midaDes?: number; midaFins?: number };

const springFilterBuilder = (data?: CacheDocumentFiltre) => {
    const des = enBytes(data?.midaDes);
    const fins = enBytes(data?.midaFins);
    return builder.and(
        builder.eq('carpeta', data?.carpeta ? `'${data.carpeta}'` : undefined),
        data?.identificador ? builder.like('identificador', data.identificador) : undefined,
        des != null ? builder.greaterEq('mida', des) : undefined,
        fins != null ? builder.lessEq('mida', fins) : undefined
    );
};

export const CacheDocumentFilter: React.FC<{ onSpringFilterChange?: (filter?: string) => void }> = (props) => (
    <StyledMuiFilter
        resourceName="cacheDocumentResource"
        code="FILTER"
        springFilterBuilder={springFilterBuilder}
        {...props}
    >
        <CacheDocumentFilterForm />
    </StyledMuiFilter>
);

export default CacheDocumentFilter;
