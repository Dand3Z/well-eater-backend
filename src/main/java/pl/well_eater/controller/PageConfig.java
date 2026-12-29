package pl.well_eater.controller;

import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import pl.well_eater.exception.ApiException;

public class PageConfig {

    static Pageable preparePageSortedByNameAsc(int page, int size) {
        requireValidPage(page, size);
        Sort sortOrder = Sort.by(Sort.Direction.ASC, "name");
        return PageRequest.of(page, size, sortOrder);
    }

    static Pageable preparePageSortedByIdAsc(int page, int size) {
        requireValidPage(page, size);
        Sort sortOrder = Sort.by(Sort.Direction.ASC, "id");
        return PageRequest.of(page, size, sortOrder);
    }

    private static void requireValidPage(int page, int size) {
        if (page < 0) {
            throw ApiException.invalidField("page", "NOT_NEGATIVE_REQUIRED", "Numer strony nie może być ujemny.");
        }
        if (size < 1) {
            throw ApiException.invalidField("size", "POSITIVE_REQUIRED", "Rozmiar strony musi być większy od zera.");
        }
    }
}
