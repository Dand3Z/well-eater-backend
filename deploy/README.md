# Wdrożenie na mikr.us

Serwer działa bez Dockera: nginx podaje frontend i przekazuje `/api/` do backendu, a backend jest usługą systemd.

| Co chcesz zrobić | Część |
|---|---|
| Na serwerze działa jeszcze wersja 1.0 | [1. Przejście z 1.0 na 2.0](#1-przejście-z-10-na-20), od góry do dołu |
| Na serwerze działa już 2.0 i masz nowszy kod | [2. Kolejna wersja](#2-kolejna-wersja) |
| Pobrać, sprawdzić lub odtworzyć kopię bazy | [3. Kopie bazy](#3-kopie-bazy) |
| Znaleźć przyczynę awarii | [4. Gdy strona nie działa](#4-gdy-strona-nie-działa) |

W poleceniach zamień:

- `SERWER` na nazwę z `~/.ssh/config` albo `ssh://użytkownik@adres:port`,
- `HOST`, `UŻYTKOWNIK` i `BAZA` na dane bazy z `/etc/default/welleater.env`.

## 1. Przejście z 1.0 na 2.0

Robisz to tylko raz. Wykonuj kroki po kolei i nie przechodź dalej, dopóki krok się nie uda.

| Kroki | Co się dzieje | Strona |
|---|---|---|
| 1–4 | przygotowanie i sprawdzenie | działa w wersji 1.0 |
| 5–7 | kopia, konfiguracja, wdrożenie | **niedostępna** |
| 8–10 | sprawdzenie i ustawienia końcowe | działa w wersji 2.0 |

Po krokach 1–4 możesz przerwać i wrócić innego dnia. Krok 5 zacznij dopiero, gdy masz czas dokończyć całość.

### Krok 1. Przygotuj projekt (Twój komputer)

Sprawdź na GitHubie, czy CI przeszło w obu repozytoriach, także E2E, bo skrypt wdrożenia go nie uruchamia.

Utwórz plik `well-eater-frontend/.env.production.local` z danymi administratora, które pokaże polityka prywatności. Git go ignoruje, ale treść będzie publiczna na stronie:

```text
VITE_WELL_EATER_ADMINISTRATOR=Imię Nazwisko, adres@example.com
```

Sprawdź, czy oba projekty budują się u Ciebie. Skrypt zrobi to jeszcze raz, ale wtedy strona będzie już wyłączona, więc lepiej znaleźć problem teraz. Uruchom Dockera, bo potrzebują go testy, i w katalogu z oboma repozytoriami:

```text
(cd well-eater-backend && sh ./mvnw clean verify)
(cd well-eater-frontend && npm ci && npm test && npm run build)
```

Oba polecenia muszą skończyć się bez błędu, a w obu repozytoriach nie może być niezatwierdzonych zmian.

### Krok 2. Prześlij konfigurację (Twój komputer)

W tym samym katalogu. Pliki trafią do Twojego katalogu domowego na serwerze i niczego jeszcze nie zmienią:

```text
tar --no-xattrs -czf - well-eater-frontend/deploy/nginx well-eater-backend/deploy/systemd | ssh SERWER 'mkdir -p konfiguracja-2.0 && tar -C konfiguracja-2.0 -xzf -'
```

### Krok 3. Sprawdź serwer (serwer)

```text
/usr/bin/java -version
command -v curl flock mariadb-dump mysqldump
df -h /srv
grep -rl 3360 /etc/nginx/sites-enabled/
ls -l /etc/nginx/sites-enabled/
```

- Java musi być w wersji 17 lub nowszej.
- Drugie polecenie musi pokazać `curl`, `flock` i co najmniej jeden z programów `mariadb-dump`, `mysqldump`. Brakujący klient bazy to pakiet `mariadb-client`.
- Jedna wersja aplikacji zajmuje około 80 MB, a zostają trzy.
- Dwa ostatnie pokazują plik z konfiguracją strony. Dalej nazywam go `well-eater`; jeśli masz inną nazwę, używaj swojej.

### Krok 4. Sprawdź dane (serwer)

Wersja 2.0 nie wystartuje, jeśli w bazie są powtórzone konta, dni, posiłki lub produkty w posiłku. Połącz się z bazą (starszy klient nazywa się `mysql`):

```text
mariadb -h HOST -P 3306 -u UŻYTKOWNIK -p BAZA
```

Zapytania tylko odczytują dane:

```sql
SELECT LOWER(TRIM(username)) AS name, GROUP_CONCAT(id) AS ids FROM users GROUP BY name HAVING COUNT(*) > 1;
SELECT CONCAT(diet_date, ' ', LOWER(TRIM(username))) AS day, GROUP_CONCAT(id) AS ids FROM diet_days GROUP BY day HAVING COUNT(*) > 1;
SELECT diet_day_id, type, GROUP_CONCAT(id) AS ids FROM meals WHERE diet_day_id IS NOT NULL GROUP BY diet_day_id, type HAVING COUNT(*) > 1;
SELECT meal_id, food_id, GROUP_CONCAT(id) AS ids, GROUP_CONCAT(amount) AS amounts FROM meal_foods GROUP BY meal_id, food_id HAVING COUNT(*) > 1;
```

Każde musi zwrócić pusty wynik (`Empty set`). Jeśli któreś coś pokaże, popraw dane według [README, „Aktualizacja bazy z wersji 1.0”](../README.md#aktualizacja-bazy-z-wersji-10), i powtórz ten krok. Wyjdź poleceniem `exit`.

### Krok 5. Zatrzymaj stronę i zrób kopię (serwer)

**Od tego miejsca strona nie działa.**

```text
sudo systemctl stop welleater
mkdir -p ~/kopia-1.0 && chmod 700 ~/kopia-1.0
mariadb-dump -h HOST -P 3306 -u UŻYTKOWNIK -p --single-transaction --no-tablespaces BAZA > ~/kopia-1.0/baza.sql
tail -1 ~/kopia-1.0/baza.sql
sudo cp /etc/nginx/sites-available/well-eater ~/kopia-1.0/nginx.conf
sudo cp /etc/systemd/system/welleater.service ~/kopia-1.0/
sudo cp /etc/default/welleater.env ~/kopia-1.0/
```

**Nie idź dalej**, jeśli `tail` nie pokazuje `Dump completed`. Wtedy uruchom starą wersję (`sudo systemctl start welleater`) i znajdź przyczynę.

Skopiuj bazę także na swój komputer. Zawiera dane użytkowników, więc nie wysyłaj jej nigdzie indziej i nie trzymaj w repozytorium:

```text
(umask 077 && ssh SERWER 'cat kopia-1.0/baza.sql' > ~/baza-1.0.sql) && tail -1 ~/baza-1.0.sql
```

Katalogów wersji 1.0 (`/home/wellEater/well-eater-backend` i `/var/www/well-eater-frontend`) nie usuwaj.

### Krok 6. Podmień konfigurację (serwer)

W `/etc/default/welleater.env` ustaw te trzy zmienne, a pozostałe zostaw:

```text
SPRING_PROFILES_ACTIVE=prod
SERVER_ADDRESS=::1
WELL_EATER_CORS_ALLOWED_ORIGINS=https://welleater.bieda.it,https://welleater.tojest.dev
```

Potem usługa, bez uruchamiania:

```text
sudo chown root:root /etc/default/welleater.env && sudo chmod 600 /etc/default/welleater.env
cd ~/konfiguracja-2.0
sudo cp well-eater-backend/deploy/systemd/welleater*.service well-eater-backend/deploy/systemd/welleater-backup.timer /etc/systemd/system/
sudo mkdir -p /etc/systemd/system/welleater.service.d
sudo cp well-eater-backend/deploy/systemd/welleater.service.d/hardening.conf /etc/systemd/system/welleater.service.d/
sudo systemctl daemon-reload
```

I nginx:

```text
sudo cp well-eater-frontend/deploy/nginx/well-eater.conf /etc/nginx/sites-available/well-eater
sudo nginx -t && sudo systemctl reload nginx
```

Gdy `nginx -t` zgłosi błąd, działa nadal stara konfiguracja; popraw go przed następnym krokiem. Do końca kroku 7 strona pokazuje błąd, bo plików nowej wersji jeszcze nie ma.

### Krok 7. Wdróż wersję 2.0 (Twój komputer)

W katalogu `well-eater-backend`:

```text
sh deploy/deploy.sh SERWER
```

Skrypt buduje i testuje projekty, przesyła je, zapisuje kopię bazy i uruchamia backend, który wykonuje migracje. Powinien skończyć na `nginx serves the page of this version` i `Installed ...`. **Od tej chwili strona znów działa.**

Jeśli backend nie wstanie, przyczyna jest w pokazanym logu:

| Co widać | Co zrobić |
|---|---|
| `226/NAMESPACE` w `systemctl status welleater` | Serwer nie pozwala na dodatkowe ograniczenia usługi. Na serwerze usuń `/etc/systemd/system/welleater.service.d/hardening.conf`, wykonaj `sudo systemctl daemon-reload` i powtórz krok 7. Reszta działa bez tego pliku |
| `Invalid configuration` | Popraw wypisane zmienne w `/etc/default/welleater.env` i powtórz krok 7. Baza jest jeszcze bez zmian |
| komunikat o powtórzonych danych | Popraw dane jak w kroku 4 i powtórz krok 7. Baza jest jeszcze bez zmian |
| coś innego | Nie zgaduj: [wróć do wersji 1.0](#powrót-do-wersji-10) i znajdź przyczynę spokojnie |

### Krok 8. Sprawdź stronę (przeglądarka i serwer)

W przeglądarce:

- `https://welleater.tojest.dev` i `https://welleater.bieda.it` otwierają stronę, także po odświeżeniu podstrony `/products`.
- Logowanie działa pod oboma adresami, dawne dni i posiłki są na miejscu, dodanie i usunięcie produktu z posiłku działa.
- Polityka prywatności (link na dole strony) pokazuje Twoje dane administratora.

Na serwerze:

```text
curl -s 'http://[::1]:8080/actuator/health'
ss -tln | grep 8080
curl -sI https://welleater.tojest.dev | grep -i cache-control
```

Wyniki to kolejno `{"status":"UP"}`, tylko adres `[::1]:8080` i `no-cache`.

### Krok 9. Ustaw adres użytkownika i sprawdź logi (serwer)

Limit logowań działa dokładniej, gdy backend zna adres użytkownika. Otwórz stronę na telefonie lub komputerze i sprawdź ostatni wpis:

```text
sudo tail -1 /var/log/nginx/well-eater.access.log
```

- **Twój publiczny adres IP:** dopisz do `/etc/default/welleater.env` wiersz `WELL_EATER_CLIENT_IP_HEADER=X-Real-IP` i wykonaj `sudo systemctl restart welleater`.
- **`2a01:4f9:c012:f2aa::1`:** pośrednik nie przekazuje adresu z Cloudflare. **Nie ustawiaj tej zmiennej**, bo limit logowań uznałby wszystkich za jedną osobę. Bez niej działa limit na konto.
- **Inny adres pośrednika:** mikr.us go zmienił. Popraw `set_real_ip_from` w repozytorium i na serwerze.

Log nginx zawiera teraz adresy IP użytkowników, czyli dane osobowe, więc nie udostępniaj go. Polityka prywatności obiecuje usuwanie go po około dwóch tygodniach. Sprawdź to:

```text
grep -E 'daily|rotate' /etc/logrotate.d/nginx
```

Wynik powinien zawierać `daily` i `rotate 14`.

### Krok 10. Włącz comiesięczną kopię (serwer)

```text
sudo systemctl enable --now welleater-backup.timer
sudo systemctl start welleater-backup.service && sudo ls -l /srv/well-eater/monthly
```

Drugie polecenie robi pierwszą kopię od razu, więc widać, że działa.

**To koniec przejścia.** `~/kopia-1.0` i oba katalogi wersji 1.0 zachowaj, aż uznasz 2.0 za sprawdzoną. Następne wersje wdrażaj według części 2.

### Powrót do wersji 1.0

Tylko gdy 2.0 nie działa i nie da się tego szybko poprawić. Wersja 1.0 nie działa ze schematem 2.0, więc trzeba też odtworzyć bazę. **Wszystko, co użytkownicy zapisali po kroku 5, przepadnie.** Na serwerze:

```text
sudo systemctl stop welleater
mariadb -h HOST -P 3306 -u UŻYTKOWNIK -p BAZA < ~/kopia-1.0/baza.sql
sudo rm -f /etc/systemd/system/welleater.service.d/hardening.conf
sudo systemctl disable --now welleater-backup.timer
sudo cp ~/kopia-1.0/welleater.service /etc/systemd/system/
sudo cp ~/kopia-1.0/welleater.env /etc/default/welleater.env
sudo systemctl daemon-reload
sudo systemctl start welleater
sudo cp ~/kopia-1.0/nginx.conf /etc/nginx/sites-available/well-eater
sudo nginx -t && sudo systemctl reload nginx
```

Stara konfiguracja nginx i usługi wskazuje stare katalogi, dlatego nic nie trzeba w nich zmieniać.

## 2. Kolejna wersja

### Wdrożenie

1. Zatwierdź i wypchnij zmiany w obu repozytoriach i poczekaj, aż CI przejdzie, także E2E.
2. Jeśli zmieniły się pliki nginx lub systemd, skopiuj je na serwer (tabela na końcu instrukcji). Skrypt ich nie zmienia, podobnie jak `/etc/default/welleater.env`.
3. Na swoim komputerze, w `well-eater-backend`, uruchom:

```text
sh deploy/deploy.sh SERWER
```

Skrypt buduje i testuje oba projekty, przesyła wersję do `/srv/well-eater/releases/DATA-COMMITY`, zatrzymuje backend, zapisuje kopię bazy, przełącza wersję i czeka, aż `/actuator/health` odpowie `UP`. Strona nie działa od zatrzymania do startu backendu, zwykle kilkanaście sekund.

### Gdy nowa wersja nie wstanie w 2 minuty

| Czy zmieniła bazę? | Co robi skrypt |
|---|---|
| nie | sam wraca do poprzedniej wersji i pokazuje log |
| tak | zatrzymuje stronę i czeka na Twoją decyzję: poprawka i ponowne wdrożenie albo `restore` |

### Gdy wersja wstała, ale działa źle

```text
sh deploy/deploy.sh SERWER status
sh deploy/deploy.sh SERWER rollback
sh deploy/deploy.sh SERWER restore
```

- `status` pokazuje wersje i kopie; niczego nie zmienia.
- `rollback` wraca do poprzedniej wersji. Odmawia, jeśli wersje różnią się migracjami bazy.
- `restore` przywraca też bazę sprzed bieżącej wersji. **Kasuje wszystko, co użytkownicy zapisali później**, dlatego prosi o potwierdzenie, a przedtem zapisuje obecny stan bazy.

Na serwerze zostają trzy ostatnie wersje. Do 1.0 te polecenia nie wracają; służy do tego [osobna procedura](#powrót-do-wersji-10).

## 3. Kopie bazy

Kopie powstają same i leżą na serwerze aplikacji, czyli na innej maszynie niż baza mikr.us:

| Kiedy | Gdzie | Ile zostaje |
|---|---|---|
| 1. dnia miesiąca o 3:30, a jeśli serwer był wtedy wyłączony, po starcie | `/srv/well-eater/monthly` | 12 |
| przed każdą nową wersją | `/srv/well-eater/backups` | 5 |

`status` pokazuje listę kopii i ostrzega, gdy od 35 dni nie powstała comiesięczna.

Obie maszyny należą do mikr.us, więc co jakiś czas, np. raz na kwartał, pobierz kopię także na swój komputer. To polecenie robi nową kopię i zapisuje ją w `~/well-eater-backups`:

```text
sh deploy/deploy.sh SERWER backup
```

Plik zawiera dane użytkowników: nie wysyłaj go nikomu i nie trzymaj w katalogu repozytorium. Czy da się go odtworzyć, sprawdzisz w Dockerze, w jednorazowej bazie bez dostępu do sieci:

```text
sh deploy/check-backup.sh ~/well-eater-backups/PLIK.sql.gz
```

### Odtworzenie

**Zastępuje całą bazę kopią**, więc znika wszystko, co zapisano później. Nazwę kopii weź ze `status`:

```text
sh deploy/deploy.sh SERWER load NAZWA.sql.gz
```

Skrypt prosi o potwierdzenie, zapisuje obecny stan bazy, wczytuje kopię i uruchamia bieżącą wersję, która w razie potrzeby sama wykona brakujące migracje.

Wracają też konta usunięte po zrobieniu kopii i dawne hasła. Jeśli wiesz, że ktoś w tym czasie usunął konto, usuń je ponownie.

Kopię z komputera najpierw odeślij na serwer:

```text
ssh SERWER 'umask 077; cat > kopia.sql.gz' < ~/well-eater-backups/PLIK.sql.gz
ssh -t SERWER 'sudo install -m 600 kopia.sql.gz /srv/well-eater/monthly/PLIK.sql.gz && rm kopia.sql.gz'
```

Nie zmieniaj nazwy pliku: zaczyna się od daty, po której `status` go pokazuje, a skrypt usuwa najstarsze kopie.

## 4. Gdy strona nie działa

Zacznij od stanu backendu:

```text
curl -s 'http://[::1]:8080/actuator/health'
```

| Wynik | Przyczyna | Co dalej |
|---|---|---|
| `{"status":"UP"}` | backend i baza działają | problem jest w nginx lub przed nim: `sudo nginx -t`, `sudo tail /var/log/nginx/well-eater.error.log` |
| `{"status":"DOWN"}` | zwykle brak połączenia z bazą | przyczynę pokaże `sudo journalctl -u welleater -n 50`; jeśli zawiodła baza mikr.us, backend sam wznowi pracę, gdy ona wróci |
| brak odpowiedzi | backend nie działa albo właśnie startuje | `systemctl status welleater` i `sudo journalctl -u welleater -n 100` |

Użytkownik podał numer błędu? Znajdź cały przebieg żądania:

```text
sudo journalctl -u welleater | grep NUMER
```

Log zajmuje zbyt dużo miejsca? `journalctl --disk-usage` pokaże ile, a `sudo journalctl --vacuum-time=60d` zostawi ostatnie dwa miesiące. Dotyczy to logów wszystkich usług na serwerze.

## Pliki i test skryptu

| Plik w repozytorium | Miejsce na serwerze |
|---|---|
| `well-eater-frontend/deploy/nginx/well-eater.conf` | `/etc/nginx/sites-available/` |
| `well-eater-backend/deploy/systemd/welleater.service` | `/etc/systemd/system/` |
| `well-eater-backend/deploy/systemd/welleater.service.d/hardening.conf` | `/etc/systemd/system/welleater.service.d/` |
| `well-eater-backend/deploy/systemd/welleater-backup.service`, `.timer` | `/etc/systemd/system/` |
| `well-eater-backend/deploy/server.sh` | `/srv/well-eater/server.sh`; wgrywa go `deploy.sh` |
| brak (hasła i klucze) | `/etc/default/welleater.env` |

Zmiany rób w repozytorium, a potem kopiuj na serwer. Po zmianie nginx wykonaj `sudo nginx -t && sudo systemctl reload nginx`, a po zmianie systemd `sudo systemctl daemon-reload`. Konfigurację nginx sprawdzają testy E2E frontendu.

Skrypt wdrożenia sprawdzisz bez dotykania produkcji na jednorazowym serwerze w Dockerze, z wersjami dobrymi i zepsutymi. Zajmuje to około 2 minut:

```text
sh ./mvnw -DskipTests package && sh deploy/test/test.sh
```
