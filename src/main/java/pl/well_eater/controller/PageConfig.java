package pl.well_eater.controller;

import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import pl.well_eater.exception.ApiException;

public class PageConfig {

    private static final int MAX_SIZE = 100;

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
        if (size > MAX_SIZE) {
            throw ApiException.invalidField("size", "TOO_LARGE", "Strona może mieć najwyżej " + MAX_SIZE + " pozycji.");
        }
        // The database layer accepts only an int as the number of skipped rows.
        if ((long) page * size > Integer.MAX_VALUE) {
            throw ApiException.invalidField("page", "TOO_LARGE", "Numer strony jest za duży.");
        }
    }
}
