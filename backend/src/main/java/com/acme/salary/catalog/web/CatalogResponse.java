package com.acme.salary.catalog.web;

import java.util.List;

import com.acme.salary.catalog.application.GetCatalogs;

public record CatalogResponse(
        List<CatalogOption> countries,
        List<CatalogOption> currencies,
        List<CatalogOption> departments) {

    public CatalogResponse {
        countries = countries == null ? List.of() : List.copyOf(countries);
        currencies = currencies == null ? List.of() : List.copyOf(currencies);
        departments = departments == null ? List.of() : List.copyOf(departments);
    }

    static CatalogResponse from(GetCatalogs.Catalogs catalogs) {
        return new CatalogResponse(
                toOptions(catalogs.countries()),
                toOptions(catalogs.currencies()),
                toOptions(catalogs.departments()));
    }

    private static List<CatalogOption> toOptions(List<GetCatalogs.Entry> entries) {
        return entries.stream()
                .map(entry -> new CatalogOption(entry.code(), entry.label()))
                .toList();
    }
}
