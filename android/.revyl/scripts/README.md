# Automação E2E (Revyl)

```powershell
cd d:\libre\android
powershell -ExecutionPolicy Bypass -File .revyl\scripts\run-e2e.ps1               # build + upload + roteiro completo
powershell -File .revyl\scripts\run-e2e.ps1 -SkipBuild                            # reaproveita o APK atual
powershell -File .revyl\scripts\run-e2e.ps1 -BuildId <uuid>                       # usa build já enviado
powershell -File .revyl\scripts\run-e2e.ps1 -KeepSession                          # mantém o device aberto
```

Cada execução cria `android\.revyl\reports\<data-hora>\` com:

| Arquivo | Conteúdo |
|---|---|
| `REPORT.md` | Tabela PASS/FAIL + todas as screenshots em ordem (abra no preview do editor) |
| `screenshots/NN_*.png` | Uma captura por passo (todas as telas e diálogos) |
| `hierarchy/NN_*.xml` | Árvore de UI de cada passo (para checar textos, `content-desc`, alvos de toque) |
| `results.json` | Resultado estruturado (para comparar execuções) |
| `perf.txt`, `device-logs.txt`, `gradle.log` | CPU/RAM, logcat e build |

`reports\latest.txt` aponta para a última execução. A pasta `reports/` é ignorada pelo git (ver `.revyl/.gitignore`).

O roteiro cobre: aceite do aviso, calibração/refeição/insulina (com vírgula decimal), insight + replay, Métricas,
Guia (calculadora, corretor "Você quis dizer", catálogo de insulinas, sensores, bulas), Assistente e as 5 abas de
Configurações (incl. atualização), terminando na Home para validar persistência. Para adicionar uma tela nova,
inclua uma linha `Step "Grupo" "nome" { ... }` em `run-e2e.ps1`.
