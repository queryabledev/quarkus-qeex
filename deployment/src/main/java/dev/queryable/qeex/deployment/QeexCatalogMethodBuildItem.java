package dev.queryable.qeex.deployment;

import io.quarkus.builder.item.MultiBuildItem;

final class QeexCatalogMethodBuildItem extends MultiBuildItem {
    final String catalog;
    final String method;
    final String descriptor;
    final int id;
    final int status;
    final boolean problem;

    QeexCatalogMethodBuildItem(String catalog, String method, String descriptor, int id, int status, boolean problem) {
        this.catalog = catalog;
        this.method = method;
        this.descriptor = descriptor;
        this.id = id;
        this.status = status;
        this.problem = problem;
    }

    String key() {
        return catalog.replace('.', '/') + "." + method + descriptor;
    }
}
