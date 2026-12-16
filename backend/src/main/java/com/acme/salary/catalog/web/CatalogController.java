package com.acme.salary.catalog.web;

import com.acme.salary.catalog.application.GetCatalogs;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/catalogs")
class CatalogController {

    private final GetCatalogs getCatalogs;

    CatalogController(GetCatalogs getCatalogs) {
        this.getCatalogs = getCatalogs;
    }

    @GetMapping
    CatalogResponse get() {
        return CatalogResponse.from(getCatalogs.get());
    }
}
