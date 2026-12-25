#!/bin/sh
# Reglas y dos TVs simuladas contra el emulador local (no toca el proyecto real)
cd "$(dirname "$0")" && exec firebase emulators:exec --only firestore --project demo-flux \
  'python3 rules_test.py | tail -1 && cd .. && ./gradlew -q testFamiliaDebugUnitTest --tests "*TwoDevicesTest*"'
