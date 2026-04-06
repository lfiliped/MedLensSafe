# MedLens Safe

App Android desenvolvida para a unidade curricular **Computação Móvel e Multisensorial**.

## Conceito
**MedLens Safe** é uma app de apoio à leitura de embalagens e rótulos de medicamentos.
A aplicação combina:

- **sensores do dispositivo**:
  - acelerómetro → avalia estabilidade da mão
  - sensor de luz ambiente → avalia condições de leitura
  - rotation vector → avalia alinhamento/tilt do dispositivo
- **CameraX**:
  - `Preview`
  - `ImageAnalysis`
  - `ImageCapture`
- **ML Kit**:
  - `Text Recognition v2`
- **enriquecimento externo**:
  - pesquisa factual em rótulos públicos do medicamento
  - síntese opcional por IA com API key configurável no próprio dispositivo

## Objetivo
Ajudar o utilizador a captar, ler e organizar informação crítica de medicamentos de forma mais segura, fornecendo orientação contextual em tempo real:
- pouca luz
- mão instável
- telemóvel demasiado inclinado
- leitura incompleta de apenas uma face da embalagem

## Fluxo principal
1. A app mostra um ecrã introdutório com objetivo, funcionalidades e aviso de utilização.
2. O utilizador inicia uma **leitura guiada de 6 faces** da embalagem:
   - frente
   - verso
   - lateral esquerda
   - lateral direita
   - topo
   - fundo
3. O OCR é agregado entre capturas para consolidar:
   - nome do medicamento
   - dosagem
   - validade
   - linhas relevantes/instruções
4. O utilizador gera um **relatório factual** com base na leitura consolidada.
5. Opcionalmente, o utilizador ativa uma **síntese por IA** com chave própria.
6. O relatório final fica disponível para consulta, partilha e histórico local.

## Funcionalidades
- ecrã inicial com explicação do objetivo e das funcionalidades
- preview da câmara em tempo real
- OCR ao vivo com destaque visual de blocos de texto reconhecidos
- fluxo guiado por 6 faces da embalagem
- extração heurística de:
  - nome do medicamento
  - dosagem
  - validade
  - observações/instruções
- captura de imagem em memória com nova análise OCR
- pesquisa factual de informação pública sobre o medicamento
- relatório final com:
  - nomes comerciais/genéricos
  - finalidade/indicações
  - advertências
  - cuidados / quando evitar
  - conservação
  - ingredientes/substâncias
- camada opcional de IA com modelo configurável
- histórico local dos relatórios efetuados
- partilha do resumo da leitura
- feedback visual sobre condições de utilização

## Stack técnica
- Kotlin
- Jetpack Compose
- CameraX 1.6.0
- ML Kit Text Recognition v2
- Android Gradle Plugin 8.10.1
- Kotlin 2.2.10
- compileSdk 36 / minSdk 24 / targetSdk 35

## Como abrir
1. Extrair o zip.
2. Abrir a pasta no Android Studio.
3. Instalar **Android SDK Platform 36** no SDK Manager.
4. Deixar o Gradle sincronizar.
5. Executar num dispositivo Android físico com câmara traseira.

## Configuração da IA opcional
No ecrã principal de leitura existe uma secção para:
- ativar/desativar IA
- guardar API key localmente
- escolher o modelo

Sem API key, a app continua a funcionar com:
- sensores
- CameraX
- OCR
- relatório factual

## Estrutura
- `app/src/main/java/com/medlenssafe/`
  - `MainActivity.kt`
  - `MedLensSafeApp.kt`
  - `viewmodel/ScannerViewModel.kt`
  - `sensors/DeviceSensorManager.kt`
  - `data/HistoryRepository.kt`
  - `data/PreferencesRepository.kt`
  - `data/MedicineKnowledgeRepository.kt`
  - `util/MedicineTextParser.kt`
  - `model/*`
  - `ui/*`
  - `ui/theme/*`

## Limitações assumidas
- a extração dos campos do medicamento é heurística e depende da qualidade do rótulo
- o enriquecimento factual depende da existência do medicamento nas fontes públicas consultadas
- a síntese por IA só funciona se o utilizador configurar uma API key válida
- a app não substitui aconselhamento médico ou farmacêutico
- o sensor de luz pode não existir em todos os dispositivos; quando indisponível a app continua a funcionar

## Sugestão para o relatório académico
Enfatizar:
- integração multisensorial real
- leitura guiada de 6 faces para reduzir omissões de informação
- uso simultâneo de sensores + CameraX + ML Kit
- geração de relatório factual a partir de dados públicos
- camada opcional de IA como enriquecimento adicional, não como fonte única
- foco em UX e segurança de utilização
