# Wdrożenie na mikr.us

Serwer działa bez Dockera: nginx podaje frontend i przekazuje `/api/` do backendu, a backend jest usługą systemd.

| Plik w repozytorium | Miejsce na serwerze |
|---|---|
| `well-eater-frontend/deploy/nginx/well-eater.conf` | `/etc/nginx/sites-available/` |
| `well-eater-backend/deploy/systemd/welleater.service` | `/etc/systemd/system/` |
| `well-eater-backend/deploy/systemd/welleater.service.d/hardening.conf` | `/etc/systemd/system/welleater.service.d/` |
| brak (hasła i klucze) | `/etc/default/welleater.env` |

Zmiany rób w repozytorium, a potem kopiuj na serwer. Konfigurację nginx sprawdzają testy E2E frontendu: cały zestaw przechodzi przez nią w prawdziwym nginx.

## Przejście z wersji 1.0 na 2.0

Backend, frontend i nginx **zmieniaj razem**. Nowa konfiguracja nginx blokuje zasoby z obcych serwerów, więc frontend 1.0 straciłby czcionkę, a frontend 2.0 nie działa z backendem 1.0. Strona będzie w tym czasie niedostępna.

W poleceniach zamień `SERWER` i `PORT` na dane logowania SSH, a `HOST`, `UŻYTKOWNIK` i `BAZA` na dane bazy z `/etc/default/welleater.env`.

### 1. Przygotowanie na swoim komputerze

W katalogu z oboma repozytoriami, na gałęzi, którą wdrażasz:

```text
(cd well-eater-backend && sh ./mvnw clean verify)
(cd well-eater-frontend && npm ci && npm run build)
tar -czf frontend-2.0.0.tar.gz -C well-eater-frontend/dist .
scp -P PORT well-eater-backend/target/well-eater-1.0.0.jar SERWER:well-eater-2.0.0.jar
scp -P PORT frontend-2.0.0.tar.gz well-eater-frontend/deploy/nginx/well-eater.conf SERWER:
scp -P PORT -r well-eater-backend/deploy/systemd SERWER:welleater-systemd
```

JAR z builda ma nadal w nazwie 1.0.0, dlatego dostaje nową nazwę przy kopiowaniu. Nie nadpisuj starego pliku.

### 2. Sprawdzenie przed zatrzymaniem

Wszystko od tego miejsca wykonujesz na serwerze.

```text
java -version
grep -rl 3360 /etc/nginx/sites-enabled/
ls -l /etc/nginx/sites-enabled/
```

- Java musi być w wersji 17 lub nowszej.
- Drugie polecenie pokazuje plik z konfiguracją strony. Dalej nazywam go `well-eater`; jeśli masz inną nazwę, używaj swojej.
- Wykonaj cztery zapytania z [README, „Aktualizacja bazy z wersji 1.0”](../README.md#aktualizacja-bazy-z-wersji-10). Każde musi zwrócić pusty wynik.

### 3. Zatrzymanie i kopia

```text
sudo systemctl stop welleater
mkdir -p ~/kopia-1.0 && chmod 700 ~/kopia-1.0
mariadb-dump -h HOST -P 3306 -u UŻYTKOWNIK -p --single-transaction --no-tablespaces BAZA > ~/kopia-1.0/baza.sql
tail -1 ~/kopia-1.0/baza.sql
sudo cp /etc/nginx/sites-available/well-eater ~/kopia-1.0/nginx.conf
sudo cp /etc/systemd/system/welleater.service ~/kopia-1.0/
sudo cp /etc/default/welleater.env ~/kopia-1.0/
```

**Nie idź dalej**, jeśli `tail` nie pokazuje `Dump completed`. Kopię trzymaj poza katalogami nginx, bo wczytałby ją jako drugą stronę. Na starszych systemach program nazywa się `mysqldump`. Skopiuj `baza.sql` także na swój komputer; zawiera dane użytkowników, więc nie wysyłaj jej nigdzie indziej.

### 4. Backend

W `/etc/default/welleater.env` ustaw (pozostałe zmienne zostaw):

```text
SPRING_PROFILES_ACTIVE=prod
SERVER_ADDRESS=::1
WELL_EATER_CORS_ALLOWED_ORIGINS=https://welleater.bieda.it,https://welleater.tojest.dev
```

`WELL_EATER_CLIENT_IP_HEADER` dopiszesz w kroku 7. Potem:

```text
sudo chown root:root /etc/default/welleater.env && sudo chmod 600 /etc/default/welleater.env
sudo install -o wellEater -g wellEater -m 644 ~/well-eater-2.0.0.jar /home/wellEater/well-eater-backend/
sudo ln -sfn well-eater-2.0.0.jar /home/wellEater/well-eater-backend/well-eater.jar
sudo cp ~/welleater-systemd/welleater.service /etc/systemd/system/
sudo mkdir -p /etc/systemd/system/welleater.service.d
sudo cp ~/welleater-systemd/welleater.service.d/hardening.conf /etc/systemd/system/welleater.service.d/
sudo systemctl daemon-reload
sudo systemctl start welleater
sudo journalctl -u welleater -f
```

Czekaj na `Started WellEaterApplication` (Ctrl+C kończy podgląd). Pierwszy start wykonuje migracje bazy.

- `226/NAMESPACE` w `systemctl status welleater`: serwer jest kontenerem, który nie pozwala na te ograniczenia. Usuń `hardening.conf`, a potem wykonaj `daemon-reload` i `restart`. Reszta działa bez niego.
- `Invalid configuration`: popraw wypisane zmienne i uruchom usługę ponownie. Nic nie zostało jeszcze zmienione w bazie.
- Komunikat o powtórzonych danych: wróć do zapytań z kroku 2. Baza też jest jeszcze bez zmian.

### 5. Frontend

```text
sudo mv /var/www/well-eater-frontend /var/www/well-eater-frontend-1.0
sudo mkdir /var/www/well-eater-frontend
sudo tar -xzf ~/frontend-2.0.0.tar.gz -C /var/www/well-eater-frontend --no-same-owner
sudo chmod -R a+rX /var/www/well-eater-frontend
```

### 6. nginx

```text
sudo cp ~/well-eater.conf /etc/nginx/sites-available/well-eater
sudo nginx -t && sudo systemctl reload nginx
```

Gdy `nginx -t` zgłosi błąd, działa nadal stara konfiguracja.

### 7. Prawdziwy adres użytkownika

Otwórz stronę na telefonie lub komputerze i sprawdź ostatni wpis:

```text
sudo tail -1 /var/log/nginx/well-eater.access.log
```

- **Twój publiczny adres IP:** dopisz do `/etc/default/welleater.env` wiersz `WELL_EATER_CLIENT_IP_HEADER=X-Real-IP` i wykonaj `sudo systemctl restart welleater`.
- **`2a01:4f9:c012:f2aa::1`:** pośrednik nie przekazuje adresu z Cloudflare. **Nie ustawiaj tej zmiennej**, bo limit logowań uznałby wszystkich za jedną osobę. Bez niej działa limit na konto.
- **Inny adres pośrednika:** mikr.us go zmienił. Popraw `set_real_ip_from` w repozytorium i na serwerze.

Od tej zmiany log nginx zawiera adresy IP użytkowników, czyli dane osobowe. Nie udostępniaj go.

### 8. Sprawdzenie całości

- `https://welleater.tojest.dev` i `https://welleater.bieda.it` otwierają stronę, także po odświeżeniu podstrony `/products`.
- Logowanie działa pod oboma adresami, dawne dni i posiłki są na miejscu, dodanie i usunięcie produktu z posiłku działa.
- `curl -s 'http://[::1]:8080/actuator/health'` zwraca `{"status":"UP"}`.
- `ss -tln | grep 8080` pokazuje tylko `[::1]:8080`.
- `curl -sI https://welleater.tojest.dev | grep -i cache-control` zwraca `no-cache`.

Kopię i stary katalog frontendu zachowaj, aż uznasz wersję 2.0 za sprawdzoną.

## Gdy strona nie działa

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

## Powrót do wersji 1.0

Wersja 1.0 nie działa ze schematem 2.0, więc trzeba też odtworzyć bazę. **Wszystko, co użytkownicy zapisali po kopii, przepadnie.**

```text
sudo systemctl stop welleater
mariadb -h HOST -P 3306 -u UŻYTKOWNIK -p BAZA < ~/kopia-1.0/baza.sql
sudo rm -f /etc/systemd/system/welleater.service.d/hardening.conf
sudo cp ~/kopia-1.0/welleater.service /etc/systemd/system/
sudo cp ~/kopia-1.0/welleater.env /etc/default/welleater.env
sudo systemctl daemon-reload
sudo systemctl start welleater
sudo mv /var/www/well-eater-frontend /var/www/well-eater-frontend-2.0
sudo mv /var/www/well-eater-frontend-1.0 /var/www/well-eater-frontend
sudo cp ~/kopia-1.0/nginx.conf /etc/nginx/sites-available/well-eater
sudo nginx -t && sudo systemctl reload nginx
```

Jeśli zawiódł sam nginx, wystarczą dwa ostatnie polecenia. Frontend 2.0 działa też ze starą konfiguracją nginx.
