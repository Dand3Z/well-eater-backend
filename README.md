# Well Eater — backend

Java 17, Spring Boot, MariaDB i Flyway. Frontend jest w osobnym repozytorium `well-eater-frontend`.

## Wymagania

- JDK 17 (`java -version`).
- Docker z działającym silnikiem i Compose v2 (`docker compose version`).
- macOS/Linux: OpenSSL i powłoka POSIX sh.
- Windows: PowerShell **7.2 lub nowszy** (`pwsh --version`), nie wbudowany Windows PowerShell 5.1. Skrypt Windows generuje klucze przez .NET, bez OpenSSL.
- Dostęp do Maven Central przy pierwszym uruchomieniu. Maven pobiera dołączony wrapper; osobna instalacja Maven nie jest wymagana.

## Pierwsze uruchomienie

### macOS / Linux

W katalogu backendu wykonaj:

```sh
sh scripts/setup-local.sh
docker compose --env-file .env.local up -d --wait
sh scripts/run-local.sh
```

Setup tworzy prywatny `.env.local` oraz unikalną lokalną parę EC P-256 dla JWT. Nie nadpisuje istniejącego pliku. Nigdy nie commituj tego pliku. Skrypt startowy ładuje go i aktywuje profil `local`; Spring sam nie wczytuje plików dotenv. Plik jest wykonywany jako konfiguracja powłoki — edytuj wyłącznie własną zaufaną kopię, wartości ze spacjami ujmuj w apostrofy.

### Windows (PowerShell 7.2+)

Uruchom Docker Desktop w trybie kontenerów Linux, otwórz `pwsh` i przejdź do katalogu backendu:

```powershell
.\scripts\setup-local.ps1
docker compose --env-file .env.local up -d --wait
.\scripts\run-local.ps1
```

Skrypty nie wymagają Git Bash, WSL ani OpenSSL. Setup zachowuje istniejący `.env.local`; nowy plik zawiera parę EC P-256 w takich samych formatach jak wersja Unix. Runner używa `mvnw.cmd`, ustawia profil local i przy zakończeniu przywraca wcześniejsze zmienne procesu. Nie wypisuje kluczy. Przechowuj plik w prywatnym katalogu użytkownika.

Jeżeli polityka uruchamiania blokuje własne lokalne skrypty, możesz dla bieżącej sesji użyć `Set-ExecutionPolicy -Scope Process -ExecutionPolicy RemoteSigned`. Polityka organizacji ma pierwszeństwo. Nie zmieniaj ustawień całego systemu.

W env używaj `NAME=value`, komentarzy w osobnych liniach i opcjonalnych pojedynczych lub podwójnych cudzysłowów wokół całej wartości. Bez interpolacji zmiennych, escape sequences ani komentarzy po wartości. To wspólny, prosty podzbiór składni obu runnerów i Compose. Nie zmieniaj istniejącego pliku wyłącznie z powodu zmiany systemu.

Kolejne uruchomienia: ponów komendę Compose i `run-local.ps1`. Zatrzymanie backendu: Ctrl+C; bazy: `docker compose --env-file .env.local down` (bez `-v`).

## Adres aplikacji

Backend słucha domyślnie na `http://localhost:8080`. Flyway tworzy schemat przy starcie, Hibernate go waliduje. Poczekaj na komunikat `Started WellEaterApplication`, potem uruchom frontend według jego README.

## Sprawdzenie działania

```sh
curl --fail 'http://localhost:8080/api/user/food/search/by-text?text=jogurt&page=0&size=10'
```

Oczekiwane: 200 i paginowana odpowiedź JSON. Na świeżej bazie lista może być pusta. Zarejestruj konto w UI, zaloguj się i dodaj produkt w „Moje Produkty”. Rejestracja tworzy zwykłego użytkownika; administratora opisuje [osobna sekcja](#pierwszy-administrator).

## Kolejne uruchomienia i zatrzymanie

Ponów `docker compose --env-file .env.local up -d --wait` i `sh scripts/run-local.sh`. Backend zatrzymujesz Ctrl+C. Bazę zatrzymujesz przez `docker compose --env-file .env.local down`; dane pozostają w wolumenie. Nie dodawaj `-v`, jeśli chcesz zachować dane. Zmiana hasła w env nie zmienia hasła użytkownika w istniejącym wolumenie bazy.

Compose, testy i E2E używają MariaDB 12.3, tak jak produkcja (współdzielona baza mikr.us). MySQL nie jest obsługiwany: ma inną składnię blokad, więc różnice wychodziłyby dopiero na serwerze. Sterownik to nadal MySQL Connector/J, dlatego dialekt Hibernate jest wpisany na stałe w `application.yml`. Flyway ostrzega przy starcie, że nie testowano go z tak nową MariaDB; migracje sprawdzają testy.

Dawna lokalna baza MySQL została w wolumenie `well-eater-backend_mysql-data`, a nowa zaczyna pusta w `well-eater-backend_mariadb-data`. MariaDB nie odczyta plików MySQL, więc ważne dane przenieś zrzutem SQL.

## Konfiguracja

`.env.example` opisuje zmienne lokalne: host/port/nazwa/użytkownik/hasło bazy oraz port aplikacji. Setup dodaje `WELL_EATER_JWT_PRIVATE_KEY` (Base64 DER PKCS#8) i `WELL_EATER_JWT_PUBLIC_KEY` (Base64 DER X.509). To para kluczy do ES256, a nie dowolne hasło tekstowe. Nie zmieniaj jednego klucza bez drugiego; zmiana pary unieważnia istniejące tokeny.

Port 3306 jest zajęty: ustaw inny `WELL_EATER_DATABASE_PORT` w `.env.local`, ponów Compose i start aplikacji. Compose udostępnia bazę wyłącznie na loopback. Host bazy dla backendu uruchamianego na komputerze to `localhost`.

Profil `local` przyjmuje żądania z frontendu pod `http://localhost:5173`, `http://127.0.0.1:5173` i `http://localhost:4173`. Inny adres, np. inny port Vite, dopisz w `.env.local` jako `WELL_EATER_CORS_ALLOWED_ORIGINS` (lista po przecinku, zastępuje domyślną).

Przy starcie z IDE ustaw profil local i przekaż zmienne z `.env.local` przez konfigurację uruchomienia — sam plik nie wystarczy.

### Produkcja

Instrukcja wdrożenia i powrotu do poprzedniej wersji: [deploy/README.md](deploy/README.md). Ustaw `SPRING_PROFILES_ACTIVE=prod` oraz komplet zmiennych:

| Zmienna | Wartość |
|---|---|
| `WELL_EATER_DATABASE_HOST`, `_PORT`, `WELL_EATER_DATABASE`, `_USER`, `_PASSWORD` | dostęp do bazy MariaDB; hasła publikowane w tym repozytorium są odrzucane |
| `WELL_EATER_JWT_PRIVATE_KEY`, `WELL_EATER_JWT_PUBLIC_KEY` | para kluczy EC P-256, inna niż lokalna |
| `WELL_EATER_CORS_ALLOWED_ORIGINS` | adresy frontendu po przecinku, np. `https://example.com,https://www.example.com`; tylko `https`, bez ścieżki, ukośnika na końcu i `*` |
| `WELL_EATER_CLIENT_IP_HEADER` | nagłówek z adresem klienta, gdy przed backendem stoi proxy: `X-Real-IP` z konfiguracją nginx z tego projektu, `CF-Connecting-IP` tuż za Cloudflare; bez proxy pomiń (patrz „Limit logowań”) |
| `SERVER_ADDRESS` | `::1`, gdy nginx działa na tym samym serwerze; domyślnie backend słucha na wszystkich adresach |
| `WELL_EATER_BACKEND_APP_PORT` | opcjonalnie, domyślnie 8080 |

Przed połączeniem z bazą `ConfigurationCheck` sprawdza ustawienia. Gdy czegoś brakuje, klucze nie tworzą pary albo pochodzą z historii repozytorium, aplikacja nie startuje i wypisuje listę wszystkich problemów, bez wartości haseł i kluczy. Bez profilu obowiązują te same zasady, tylko adresy frontendu mogą używać `http`. Hasła i adresy domyślne ma wyłącznie profil `local`, którego nie można łączyć z `prod`.

Jeśli serwer ma jeszcze zmienną `JWT_PUBLICKEY` z czasów wersji 1.0, musi ona zawierać ten sam klucz co `WELL_EATER_JWT_PUBLIC_KEY`, bo ma pierwszeństwo. Po wdrożeniu 2.0 można ją usunąć.

### Pierwszy administrator

Gdy w bazie nie ma żadnego administratora, backend utworzy go przy starcie z dwóch zmiennych:

```sh
WELL_EATER_ADMIN_USERNAME=admin
WELL_EATER_ADMIN_PASSWORD=...   # co najmniej 12 znaków, najwyżej 72 bajty
```

Lokalnie dopisz je do `.env.local`, na serwerze do pliku ze zmiennymi usługi. Po starcie log pokaże `Created the first administrator`. **Usuń wtedy obie zmienne naraz**, bo ustawienie tylko jednej blokuje start.

Jeśli administrator już istnieje, zmienne są ignorowane: nie zmieniają hasła ani nie dodają kolejnego konta. Jeśli nazwa należy do zwykłego użytkownika, aplikacja nie startuje, zamiast nadać mu uprawnienia.

## Dostęp do API

Gość może się zarejestrować, zalogować i przeszukiwać katalog czterema adresami `search/by-*`. `/api/user/**` wymaga roli `USER`, `/api/admin/**` roli `ADMIN`, a wszystkie inne adresy są zamknięte. Publiczne adresy są wymienione w `SecurityConfig`; nowy trzeba dopisać tam jawnie. Jedyną metodą uwierzytelnienia jest `Authorization: Bearer <token>`. Token jest ważny 12 godzin (`jwt.expiration-time`), a logowanie zwraca ten czas w `expiresAt`. Konto i role są czytane z bazy przy każdym żądaniu, więc usunięcie konta lub odebranie roli działa od razu.

CORS przepuszcza tylko adresy z `WELL_EATER_CORS_ALLOWED_ORIGINS`, bez ciasteczek, z nagłówkami żądania `Authorization` i `Content-Type`. Gdy frontend zacznie wysyłać inny nagłówek, dopisz go w `CorsConfig`.

## Zasady kont

Nowe konto: nazwa 5–50 znaków, hasło od 8 znaków do 72 bajtów (limit BCrypt; polska litera zajmuje 2 bajty). Nazwy są zapisywane małymi literami, bez spacji na brzegach, a logowanie przyjmuje dowolną wielkość liter. Istniejące konta zachowują hasła, nawet krótsze.

## Aktualizacja bazy z wersji 1.0

Migracje V13–V16 ujednolicają nazwy kont (razem z ich dniami i produktami) oraz pilnują, żeby użytkownik miał jeden dzień na datę, dzień jeden posiłek danego typu, a posiłek jedną pozycję danego produktu.

Jeśli obecne dane łamią te zasady, `UpgradeCheck` zatrzymuje start i wypisuje identyfikatory, zanim cokolwiek zmieni w bazie. Niczego nie kasuje, bo tylko właściciel danych wie, który wpis jest właściwy. Sprawdź to przed wdrożeniem; zapytania tylko odczytują dane, a pusty wynik oznacza brak problemu:

```sql
SELECT LOWER(TRIM(username)) AS name, GROUP_CONCAT(id) AS ids FROM users GROUP BY name HAVING COUNT(*) > 1;
SELECT CONCAT(diet_date, ' ', LOWER(TRIM(username))) AS day, GROUP_CONCAT(id) AS ids FROM diet_days GROUP BY day HAVING COUNT(*) > 1;
SELECT diet_day_id, type, GROUP_CONCAT(id) AS ids FROM meals WHERE diet_day_id IS NOT NULL GROUP BY diet_day_id, type HAVING COUNT(*) > 1;
SELECT meal_id, food_id, GROUP_CONCAT(id) AS ids, GROUP_CONCAT(amount) AS amounts FROM meal_foods GROUP BY meal_id, food_id HAVING COUNT(*) > 1;
```

**Przed każdą poprawką zrób kopię bazy.** Polecenia od `START TRANSACTION` wykonuj razem; dopóki nie wykonasz `COMMIT`, cofniesz je przez `ROLLBACK`.

Dwa konta o tej samej nazwie: zmień nazwę jednego we wszystkich trzech tabelach. `CAST` jest potrzebny, bo baza domyślnie nie rozróżnia wielkości liter:

```sql
START TRANSACTION;
UPDATE diet_days SET username = 'nowa-nazwa' WHERE CAST(username AS BINARY) = 'Jan';
UPDATE foods SET added_by = 'nowa-nazwa' WHERE CAST(added_by AS BINARY) = 'Jan';
UPDATE users SET username = 'nowa-nazwa' WHERE CAST(username AS BINARY) = 'Jan';
COMMIT;
```

Powtórzony dzień: porównaj zawartość obu i usuń zbędny (tu o identyfikatorze 2). Pozycje posiłków znikną razem z posiłkami:

```sql
SELECT m.diet_day_id, m.type, f.name, mf.amount FROM meals m
LEFT JOIN meal_foods mf ON mf.meal_id = m.id LEFT JOIN foods f ON f.id = mf.food_id WHERE m.diet_day_id IN (1, 2);

START TRANSACTION;
DELETE FROM meals WHERE diet_day_id = 2;
DELETE FROM diet_days WHERE id = 2;
COMMIT;
```

Powtórzony posiłek usuń przez `DELETE FROM meals WHERE id = ...`, a powtórzony produkt przez `DELETE FROM meal_foods WHERE id = ...`. Jeśli obie ilości produktu były prawdziwe, najpierw wpisz ich sumę w pozycji, która zostaje.

Migracje V18–V22 zapisują w każdej pozycji posiłku nazwę, jednostkę i wartości odżywcze produktu. Istniejące pozycje dostają wartości obecne w chwili aktualizacji; wcześniejszych, już nadpisanych, nie da się odtworzyć.

**Powrót do wersji 1.0** wymaga przywrócenia kopii bazy sprzed aktualizacji. Stara aplikacja nie zapisuje tych wartości, więc na nowej bazie nie doda produktu do posiłku. Przed aktualizacją zatrzymaj starą aplikację, żeby po zrobieniu kopii nic już nie zapisywała.

## Limit logowań

W ciągu 15 minut od pierwszej pomyłki backend dopuszcza 5 nieudanych logowań na konto z jednego adresu IP, 30 z jednego adresu i 50 na jedno konto. Potem zwraca 429 z nagłówkiem `Retry-After` (sekundy) i nie sprawdza hasła. Udane logowanie zeruje licznik konta dla tego adresu. Zalogowani użytkownicy pracują dalej.

Za proxy ustaw `WELL_EATER_CLIENT_IP_HEADER`. Bez tego backend nie zna adresów i liczy tylko 5 pomyłek na konto, więc obca osoba może na 15 minut zablokować komuś logowanie. Nagłówkowi można ufać tylko wtedy, gdy do backendu nie da się wejść z pominięciem proxy; inaczej atakujący wpisze w nim dowolny adres.

Liczniki są w pamięci: restart je zeruje, a przy kilku instancjach każda liczy osobno.

## Błędy API

Każdy błąd ma format `application/problem+json` z polami `status`, `code`, `detail`, `fieldErrors` i `requestId`. Kody i znaczenie opisuje ADR 0001 w repozytorium frontendu (`docs/adr/0001-refactor-contracts.md`), a ich lista jest w `ErrorCode`.

W kodzie rzucaj `ApiException`; kontrolery nie potrzebują `try/catch`, bo odpowiedzi tworzy `ApiExceptionHandler`. Cudzy zasób zwraca 404, żeby nie ujawniać, że istnieje.

`requestId` jest też w nagłówku `X-Request-ID` i w każdej linii logu z tego żądania. Gdy użytkownik zgłosi błąd 500, znajdź po nim przyczynę: `journalctl -u welleater | grep <requestId>`.

## Stan aplikacji i logi

`GET /actuator/health` zwraca `{"status":"UP"}` i 200, a gdy aplikacja nie ma połączenia z bazą, `{"status":"DOWN"}` i 503. Szczegóły są tylko w logu. Pozostałe adresy Actuatora są wyłączone, a nginx nie przekazuje na zewnątrz niczego poza `/api/`.

Baza, która milknie, nie blokuje żądań: backend czeka na połączenie i na odpowiedź po 5 sekund. Migracje mają osobne połączenie bez tego limitu, żeby nie zostały przerwane w połowie.

Log jest zwykłym tekstem, wygodnym w `journalctl`. Jeśli logi ma kiedyś czytać program, ustaw `LOGGING_STRUCTURED_FORMAT_CONSOLE=ecs`, a każda linia będzie obiektem JSON z tym samym `requestId`. Co robić, gdy strona nie działa: [deploy/README.md](deploy/README.md#gdy-strona-nie-działa).

## Build i testy

```sh
./mvnw -DskipTests package
./mvnw test
```

Na Windowsie odpowiednikami są `.\mvnw.cmd -DskipTests package` i `.\mvnw.cmd test`. Do sprawdzenia API w PowerShellu użyj `curl.exe` zamiast ewentualnego aliasu `curl`.

Testy aktywują profil `test` przez Surefire. Wymagają działającego Dockera (na Windows Docker Desktop w trybie kontenerów Linux). Testcontainers sam uruchamia jednorazową MariaDB 12.3 na losowym porcie i usuwa ją po testach. Nie uruchamiaj Compose ani skryptu run-local na potrzeby testów. Pierwszy przebieg pobiera zależności i obrazy MariaDB oraz Ryuk.

Testy nie wczytują `.env.local` i nie korzystają z lokalnej ani produkcyjnej bazy. Adres i hasło dostarcza kontener, para kluczy JWT powstaje w pamięci JVM. Brak Dockera oznacza błąd testów, a nie ich pominięcie. Flyway wykonuje rzeczywiste migracje; Hibernate używa `validate`, nigdy nie tworzy schematu za migracje. Profil testowy znajduje się wyłącznie w `src/test/resources`, poza artefaktem aplikacji.

Testy sprawdzają migrację pustego schematu, zapis i odczyt kompletnego dnia, JWT oraz wszystkie endpointy HTTP z perspektywy gościa, dwóch użytkowników i administratora (`ApiTest`). Nowy endpoint trzeba dopisać do listy `ENDPOINTS` w `ApiTest` razem z regułą dostępu, inaczej test nie przejdzie. Klasy testów z bazą rozszerzają `IntegrationTest`. Metoda serwisu, która zapisuje więcej niż raz, musi mieć `@Transactional`; awarię bazy w połowie zapisu wymusza w teście `whileDatabaseRejects`. Wzorzec użycia kontenera: [dokumentacja Testcontainers MySQL](https://java.testcontainers.org/modules/databases/mysql/).

## Problemy

- Docker niedostępny: uruchom silnik Docker i sprawdź `docker info`.
- Connection refused: sprawdź `docker compose --env-file .env.local ps` i logi `docker compose --env-file .env.local logs db`.
- `Invalid configuration` przy starcie: ustaw wypisane zmienne; lokalnie użyj skryptu startowego lub przekaż komplet zmiennych w IDE razem z profilem `local`.
- Przeglądarka zgłasza błąd CORS, a API odpowiada 403: dopisz adres frontendu do `WELL_EATER_CORS_ALLOWED_ORIGINS`.
- Błąd Flyway/validate: zachowaj log i sprawdź zgodność bazy; nie usuwaj migracji ani danych jako automatycznej naprawy.

## CI backendu (GitHub Actions)

Workflow `.github/workflows/backend-ci.yml` uruchamia się przy każdym pushu, pull requeście i ręcznie przez Actions → Backend CI → Run workflow. Używa Ubuntu 24.04, JDK 17 Temurin i Maven Wrappera. Wynik checka ma nazwę `Build and test (Java 17 / MariaDB)`.

Polecenie `sh ./mvnw --batch-mode --no-transfer-progress clean verify` kompiluje kod, wykonuje testy i buduje JAR. Testcontainers uruchamia własną MariaDB, Flyway wykonuje migracje, Hibernate waliduje schemat. Nie trzeba konfigurować sekretów GitHub ani uruchamiać bazy przez Compose. Brak Dockera, błąd migracji, testu lub builda kończy job niepowodzeniem. Kolejny commit anuluje wcześniejszy przebieg dla tej samej gałęzi/PR.

Raporty Surefire/Failsafe są dostępne w Artifacts danego przebiegu przez 14 dni, także po błędzie testów, jeśli raporty zdążyły powstać. Po sukcesie dostępny jest też JAR przez 7 dni. Nie jest on automatycznie wdrażany.

**Blokowanie merge wymaga ustawienia na GitHubie.** Sam plik workflow zgłasza wynik, ale nie włącza ochrony gałęzi. Po pierwszym przebiegu w Settings → Rules → Rulesets (lub Branches → Branch protection) dla gałęzi docelowej włącz wymaganie pull requestu i przejścia status checks, a jako wymagany wybierz `Build and test (Java 17 / MariaDB)`. Ogranicz możliwość pomijania reguł, jeśli blokada ma dotyczyć także administratora. Zapisanie ustawień i sprawdzenie blokady na nieudanym PR domyka konfigurację po stronie GitHuba.

Podstawa konfiguracji: [GitHub — Java with Maven](https://docs.github.com/en/actions/tutorials/build-and-test-code/java-with-maven).

## Aktualizacje zależności (Dependabot)

[dependabot.yml](.github/dependabot.yml) co poniedziałek tworzy na gałąź `WELL-EATER_2_0_DEV` najwyżej dwa pull requesty: jeden z drobnymi aktualizacjami bibliotek (minor i patch), drugi z aktualizacjami GitHub Actions. Scalaj je dopiero po przejściu CI.

GitHub czyta ten plik **tylko z domyślnej gałęzi** (`master`), więc zmiany w nim muszą trafić także tam. Po scaleniu wersji 2.0 do `master` usuń oba wpisy `target-branch`.

Duże aktualizacje (major) są pomijane, bo wymagają zmian w kodzie i mają osobne zadania. Dependabot nie pilnuje wersji `tomcat.version` i `jackson-bom.version` w `pom.xml`: nadpisują one wersje ze Spring Boota i trzeba je sprawdzać ręcznie.
