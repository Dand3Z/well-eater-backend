# Wdrożenie na mikr.us

Serwer działa bez Dockera: nginx podaje frontend i przekazuje `/api/` do backendu, a backend jest usługą systemd.

| Plik w repozytorium | Miejsce na serwerze |
|---|---|
| `well-eater-frontend/deploy/nginx/well-eater.conf` | `/etc/nginx/sites-available/` |
| `well-eater-backend/deploy/systemd/welleater.service` | `/etc/systemd/system/` |
| `well-eater-backend/deploy/systemd/welleater.service.d/hardening.conf` | `/etc/systemd/system/welleater.service.d/` |
| brak (hasła i klucze) | `/etc/default/welleater.env` |
| `well-eater-backend/deploy/systemd/welleater-backup.service`, `.timer` | `/etc/systemd/system/` |
| `well-eater-backend/deploy/server.sh` | `/srv/well-eater/server.sh`; wgrywa go `deploy.sh` |

Zmiany rób w repozytorium, a potem kopiuj na serwer. Konfigurację nginx sprawdzają testy E2E frontendu: cały zestaw przechodzi przez nią w prawdziwym nginx.

## Nowa wersja

Za pierwszym razem utwórz `well-eater-frontend/.env.production.local` z danymi administratora, które pokaże polityka prywatności. Plik jest ignorowany przez Git, ale jego treść będzie publiczna na stronie:

```text
VITE_WELL_EATER_ADMINISTRATOR=Imię Nazwisko, adres@example.com
```

Zatwierdź zmiany w obu repozytoriach i z katalogu `well-eater-backend` uruchom:

```text
sh deploy/deploy.sh SERWER
```

`SERWER` to nazwa z `~/.ssh/config` albo `ssh://użytkownik@adres:port`. Skrypt:

1. buduje oba projekty i uruchamia ich testy (E2E nie, więc sprawdź najpierw, czy przeszły w CI),
2. przesyła wersję do `/srv/well-eater/releases/DATA-COMMITY`,
3. zatrzymuje backend, zapisuje kopię bazy, przełącza wersję i czeka, aż `/actuator/health` odpowie `UP`.

Strona nie działa od zatrzymania do startu backendu, zwykle kilkanaście sekund. Jeśli nowa wersja nie wstanie w 2 minuty:

| Czy zmieniła bazę? | Co robi skrypt |
|---|---|
| nie | sam wraca do poprzedniej wersji i pokazuje log |
| tak | zatrzymuje stronę i czeka na Twoją decyzję: poprawka i ponowne wdrożenie albo `restore` |

Pozostałe polecenia:

```text
sh deploy/deploy.sh SERWER status
sh deploy/deploy.sh SERWER rollback
sh deploy/deploy.sh SERWER restore
```

- `rollback` wraca do poprzedniej wersji. Odmawia, jeśli wersje różnią się migracjami bazy.
- `restore` przywraca też bazę sprzed bieżącej wersji. **Kasuje wszystko, co użytkownicy zapisali później**, dlatego prosi o potwierdzenie, a przedtem zapisuje obecny stan bazy.

Na serwerze zostają trzy ostatnie wersje i pięć ostatnich kopii (`/srv/well-eater/backups`, dostępne tylko dla roota). Skrypt nie zmienia nginx, systemd ani `/etc/default/welleater.env`; zmiany w nich kopiuj ręcznie.

Skrypt sprawdzisz bez dotykania produkcji na jednorazowym serwerze w Dockerze, z wersjami dobrymi i zepsutymi. Zajmuje to około 2 minut:

```text
sh ./mvnw -DskipTests package && sh deploy/test/test.sh
```

## Kopie bazy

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

## Przejście z wersji 1.0 na 2.0

Tylko ten jeden raz trzeba przygotować serwer ręcznie. Strona będzie w tym czasie niedostępna, bo backend, frontend i nginx muszą zmienić się razem.

W poleceniach zamień `SERWER` na adres SSH, a `HOST`, `UŻYTKOWNIK` i `BAZA` na dane bazy z `/etc/default/welleater.env`.

### 1. Przesłanie konfiguracji

Na swoim komputerze, w katalogu z oboma repozytoriami:

```text
tar --no-xattrs -czf - well-eater-frontend/deploy/nginx well-eater-backend/deploy/systemd | ssh SERWER 'mkdir -p konfiguracja-2.0 && tar -C konfiguracja-2.0 -xzf -'
```

### 2. Sprawdzenie przed zatrzymaniem

Na serwerze:

```text
java -version
command -v curl mariadb-dump mysqldump flock
grep -rl 3360 /etc/nginx/sites-enabled/
ls -l /etc/nginx/sites-enabled/
df -h /srv
```

- Java musi być w wersji 17 lub nowszej.
- Drugie polecenie musi pokazać `curl`, `flock` i co najmniej jeden z programów `mariadb-dump`, `mysqldump`. Brakujący klient bazy to pakiet `mariadb-client`.
- Trzecie pokazuje plik z konfiguracją strony. Dalej nazywam go `well-eater`; jeśli masz inną nazwę, używaj swojej.
- Jedna wersja zajmuje około 80 MB, a zostają trzy.
- Wykonaj cztery zapytania z [README, „Aktualizacja bazy z wersji 1.0”](../README.md#aktualizacja-bazy-z-wersji-10). Każde musi zwrócić pusty wynik.

### 3. Zatrzymanie i kopia wersji 1.0

```text
sudo systemctl stop welleater
mkdir -p ~/kopia-1.0 && chmod 700 ~/kopia-1.0
mariadb-dump -h HOST -P 3306 -u UŻYTKOWNIK -p --single-transaction --no-tablespaces BAZA > ~/kopia-1.0/baza.sql
tail -1 ~/kopia-1.0/baza.sql
sudo cp /etc/nginx/sites-available/well-eater ~/kopia-1.0/nginx.conf
sudo cp /etc/systemd/system/welleater.service ~/kopia-1.0/
sudo cp /etc/default/welleater.env ~/kopia-1.0/
```

**Nie idź dalej**, jeśli `tail` nie pokazuje `Dump completed`. Kopię trzymaj poza katalogami nginx, bo wczytałby ją jako drugą stronę. Skopiuj `baza.sql` także na swój komputer; zawiera dane użytkowników, więc nie wysyłaj jej nigdzie indziej. Katalogów wersji 1.0 (`/home/wellEater/well-eater-backend` i `/var/www/well-eater-frontend`) nie usuwaj.

### 4. Ustawienia i usługa

W `/etc/default/welleater.env` ustaw (pozostałe zmienne zostaw):

```text
SPRING_PROFILES_ACTIVE=prod
SERVER_ADDRESS=::1
WELL_EATER_CORS_ALLOWED_ORIGINS=https://welleater.bieda.it,https://welleater.tojest.dev
```

`WELL_EATER_CLIENT_IP_HEADER` dopiszesz w kroku 6. Potem:

```text
sudo chown root:root /etc/default/welleater.env && sudo chmod 600 /etc/default/welleater.env
cd ~/konfiguracja-2.0
sudo cp well-eater-backend/deploy/systemd/welleater*.service well-eater-backend/deploy/systemd/welleater-backup.timer /etc/systemd/system/
sudo mkdir -p /etc/systemd/system/welleater.service.d
sudo cp well-eater-backend/deploy/systemd/welleater.service.d/hardening.conf /etc/systemd/system/welleater.service.d/
sudo systemctl daemon-reload
sudo cp well-eater-frontend/deploy/nginx/well-eater.conf /etc/nginx/sites-available/well-eater
sudo nginx -t && sudo systemctl reload nginx
```

Gdy `nginx -t` zgłosi błąd, działa nadal stara konfiguracja; popraw go przed następnym krokiem.

### 5. Wdrożenie

Na swoim komputerze, w `well-eater-backend`:

```text
sh deploy/deploy.sh SERWER
```

Pierwszy start wykonuje migracje. Skrypt powinien skończyć na `Installed ...`. Jeśli backend nie wstanie, przyczyna jest w pokazanym logu:

- `226/NAMESPACE` w `systemctl status welleater`: serwer jest kontenerem, który nie pozwala na dodatkowe ograniczenia. Usuń `/etc/systemd/system/welleater.service.d/hardening.conf`, wykonaj `sudo systemctl daemon-reload` i wdróż ponownie. Reszta działa bez tego pliku.
- `Invalid configuration`: popraw wypisane zmienne i wdróż ponownie. Baza jest jeszcze bez zmian.
- Komunikat o powtórzonych danych: wróć do zapytań z kroku 2. Baza też jest jeszcze bez zmian.

### 6. Prawdziwy adres użytkownika

Otwórz stronę na telefonie lub komputerze i sprawdź ostatni wpis:

```text
sudo tail -1 /var/log/nginx/well-eater.access.log
```

- **Twój publiczny adres IP:** dopisz do `/etc/default/welleater.env` wiersz `WELL_EATER_CLIENT_IP_HEADER=X-Real-IP` i wykonaj `sudo systemctl restart welleater`.
- **`2a01:4f9:c012:f2aa::1`:** pośrednik nie przekazuje adresu z Cloudflare. **Nie ustawiaj tej zmiennej**, bo limit logowań uznałby wszystkich za jedną osobę. Bez niej działa limit na konto.
- **Inny adres pośrednika:** mikr.us go zmienił. Popraw `set_real_ip_from` w repozytorium i na serwerze.

Od tej zmiany log nginx zawiera adresy IP użytkowników, czyli dane osobowe. Nie udostępniaj go. Polityka prywatności obiecuje usuwanie go po około dwóch tygodniach; sprawdź, że `cat /etc/logrotate.d/nginx` pokazuje `daily` i `rotate 14`.

### 7. Comiesięczna kopia

```text
sudo systemctl enable --now welleater-backup.timer
sudo systemctl start welleater-backup.service && sudo ls -l /srv/well-eater/monthly
```

Drugie polecenie robi pierwszą kopię od razu, więc widać, że działa.

### 8. Sprawdzenie całości

- `https://welleater.tojest.dev` i `https://welleater.bieda.it` otwierają stronę, także po odświeżeniu podstrony `/products`.
- Logowanie działa pod oboma adresami, dawne dni i posiłki są na miejscu, dodanie i usunięcie produktu z posiłku działa.
- `curl -s 'http://[::1]:8080/actuator/health'` zwraca `{"status":"UP"}`.
- `ss -tln | grep 8080` pokazuje tylko `[::1]:8080`.
- `curl -sI https://welleater.tojest.dev | grep -i cache-control` zwraca `no-cache`.

Kopię i oba katalogi wersji 1.0 zachowaj, aż uznasz wersję 2.0 za sprawdzoną.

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

Dotyczy tylko pierwszego przejścia; później wystarczą `rollback` i `restore`. Wersja 1.0 nie działa ze schematem 2.0, więc trzeba też odtworzyć bazę. **Wszystko, co użytkownicy zapisali po kopii, przepadnie.**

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
