package com.hike.contact.tenant.routing;

import com.hike.contact.tenant.context.TenantContext;
import org.springframework.jdbc.datasource.lookup.AbstractRoutingDataSource;

import javax.sql.DataSource;

public class TenantRoutingDataSource extends AbstractRoutingDataSource {

    private final TenantDataSourceManager tenantDataSourceManager;

    public TenantRoutingDataSource(TenantDataSourceManager tenantDataSourceManager) {
        this.tenantDataSourceManager = tenantDataSourceManager;
    }

    @Override
    protected Object determineCurrentLookupKey() {
        return TenantContext.getTenantId();
    }

    @Override
    protected DataSource determineTargetDataSource() {
        String tenantId = (String) determineCurrentLookupKey();
        if (tenantId == null) {
            throw new IllegalStateException("No tenant context set. Ensure X-Api-Domain header is provided.");
        }
        return tenantDataSourceManager.getOrCreateDataSource(tenantId);
    }

    @Override
    public void afterPropertiesSet() {
        // No-op: target data sources are resolved dynamically
    }
}
