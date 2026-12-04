# Локальная геолокация IP

Каталог подключается к бэкенду в Docker Compose только для чтения. Публичные IPv4 и IPv6 проверяются по локальной базе MMDB. Регистрационные данные RDAP запрашиваются отдельно из карточки IP.

Для установки DB-IP City Lite на Windows запустите команду из корня проекта в PowerShell 7. [Страница базы DB-IP](https://db-ip.com/db/download/ip-to-city-lite)

```powershell
pwsh -File geoip/install-dbip.ps1
```

В других системах можно скачать и распаковать MMDB с той же страницы и сохранить его как `geoip/dbip-city-lite.mmdb`. Для MaxMind GeoLite2 положите в каталог `GeoLite2-City.mmdb` или `GeoLite2-Country.mmdb`. Aizo предпочитает GeoLite2 City, затем DB-IP City Lite, затем GeoLite2 Country. Country содержит сведения на уровне страны. Разместите актуальный файл согласно условиям поставщика. [Документация MaxMind](https://dev.maxmind.com/geoip/geolite2-free-geolocation-data/)

После установки или обновления файла перезапустите бэкенд командой `docker compose restart backend`. При запуске Maven из `backend` используется тот же каталог `../geoip`. Для другого расположения задайте `AIZO_GEOIP_DIRECTORY` в среде Java.

Данные DB-IP предоставляются по лицензии CC BY 4.0. [DB-IP](https://db-ip.com/) · [Лицензия](https://creativecommons.org/licenses/by/4.0/)
