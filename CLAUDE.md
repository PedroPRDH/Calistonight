# Calistonight

Host GameStream para tablets y teléfonos Android, para usar con el cliente Moonlight oficial sin modificarlo.

- Antes de seguir, leer `docs/continuar.md` y `docs/arquitectura.md`.
- Hablar con el usuario en español (voseo). Código y comentarios en inglés; UI en inglés y español.
- Licencia GPL-3.0: cada archivo fuente lleva `SPDX-License-Identifier: GPL-3.0-only`. Acreditar el código adaptado.
- Los módulos de `core/` y `protocol/` no dependen de Android.
- Comprobar cambios con `./gradlew test :app:assembleDebug` y `tools/interop/run.sh`.
