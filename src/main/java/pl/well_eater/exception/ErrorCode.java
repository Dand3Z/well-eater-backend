package pl.well_eater.exception;

import org.springframework.http.HttpStatus;

/** Stable codes from ADR 0001; clients decide by code and status, texts are only a fallback. */
public enum ErrorCode {
    VALIDATION_FAILED(HttpStatus.BAD_REQUEST, "Nieprawidłowe dane", "Popraw wskazane pola."),
    MALFORMED_REQUEST(HttpStatus.BAD_REQUEST, "Nieprawidłowe żądanie", "Nie udało się odczytać żądania."),
    AUTHENTICATION_REQUIRED(HttpStatus.UNAUTHORIZED, "Wymagane logowanie", "Zaloguj się, aby kontynuować."),
    INVALID_TOKEN(HttpStatus.UNAUTHORIZED, "Wymagane logowanie", "Zaloguj się ponownie."),
    INVALID_CREDENTIALS(HttpStatus.UNAUTHORIZED, "Błędne dane logowania", "Nazwa użytkownika lub hasło są nieprawidłowe."),
    ACCESS_DENIED(HttpStatus.FORBIDDEN, "Brak uprawnień", "Nie masz uprawnień do tej operacji."),
    RESOURCE_NOT_FOUND(HttpStatus.NOT_FOUND, "Nie znaleziono", "Zasób nie istnieje lub nie masz do niego dostępu."),
    RESOURCE_CONFLICT(HttpStatus.CONFLICT, "Konflikt danych", "Taki element już istnieje."),
    CONCURRENT_CHANGE(HttpStatus.CONFLICT, "Dane zmienione w międzyczasie", "Te dane właśnie się zmieniły. Odśwież stronę i spróbuj ponownie."),
    PRODUCT_UNAVAILABLE(HttpStatus.CONFLICT, "Produkt niedostępny", "Wybierz inny produkt."),
    USERNAME_TAKEN(HttpStatus.CONFLICT, "Nazwa niedostępna", "Wybierz inną nazwę użytkownika."),
    TOO_MANY_ATTEMPTS(HttpStatus.TOO_MANY_REQUESTS, "Zbyt wiele prób", "Zbyt wiele nieudanych prób logowania. Spróbuj ponownie później."),
    INTERNAL_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "Błąd serwera", "Wystąpił nieoczekiwany błąd. Spróbuj ponownie później.");

    final HttpStatus status;
    final String title;
    final String detail;

    ErrorCode(HttpStatus status, String title, String detail) {
        this.status = status;
        this.title = title;
        this.detail = detail;
    }
}
