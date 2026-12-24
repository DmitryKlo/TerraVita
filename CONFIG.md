# TerraVita 0.3.0 · Settings / Настройки

[English guide](EXTENSIONS.md) · [Руководство на русском](EXTENSIONS.ru.md) · [JSON Schema](examples/terravita.schema.json)

Use these keys inside `settings`. Run `/terravita config get trees.stepTicks` to check an effective value. A day is 24,000 ecological ticks. Rooting and growth step limits use server ticks. Budgets are upper bounds. A busy server can do less work.

Ключи задаются внутри `settings`. Команда `/terravita config get trees.stepTicks` покажет действующее значение. Сутки соответствуют 24 000 тикам модели. Минимальные интервалы укоренения и роста считаются в серверных тиках. Лимиты задают верхнюю границу работы за тик. Под нагрузкой сервер может обработать меньше.

| Key / Ключ | Type / Тип | Default / Базовое | Range / Диапазон | Effect | Действие |
| --- | --- | ---: | --- | --- | --- |
| `animals.grazing` | boolean | `true` | true / false | Enable eating plants and carrying seeds | Разрешить поедание растений и перенос семян |
| `animals.grazingCooldownTicks` | integer | `800` | 20…24000 | Ticks between eating and returning seeds to the ground | Тики от поедания до возврата семян на землю |
| `animals.nutrients` | number | `0.026` | 0…1 | Nutrients added by droppings | Питание почвы от помёта |
| `animals.organicMatter` | number | `0.065` | 0…1 | Organic matter added by droppings | Органика от помёта |
| `animals.restTicks` | integer | `1400` | 20…24000 | Ticks before feeding again after depositing seeds | Пауза до следующего кормления после возврата семян |
| `bees.autumnEffort` | number | `0.32` | 0…1 | Autumn activity factor | Коэффициент осенней активности |
| `bees.broodReserve` | number | `34.0` | 10…4096 | Minimum food reserve for brood | Минимальный запас пищи для расплода |
| `bees.flowerRadius` | integer | `9` | 1…24 | Wild flower search radius in blocks | Радиус поиска диких цветов в блоках |
| `bees.flowersPerBee` | integer | `6` | 1…64 | Flowers needed to sustain each additional bee | Число цветов на дополнительную пчелу |
| `bees.localLimit` | integer | `6` | 2…48 | Population limit for the local 48-block census | Предел пчёл в локальном учёте радиусом 48 блоков |
| `bees.nectarPerFlower` | number | `0.34` | 0…4 | Food from a flower before light and competition | Пища от цветка до поправок на свет и конкуренцию |
| `bees.nestSpacing` | integer | `32` | 8…64 | Nest exclusion radius and food competition range | Радиус исключения гнёзд и конкуренции за корм |
| `bees.nestsPerArea` | integer | `2` | 1…16 | Managed nest ceiling within 64 blocks when placing a nest | Предел гнёзд TerraVita в 64 блоках при создании нового |
| `bees.newNests` | boolean | `true` | true / false | Allow founding new managed bee nests | Разрешить создание новых гнёзд |
| `bees.pollinationDays` | integer | `2` | 1…30 | Duration of pollination in days | Длительность эффекта опыления в сутках |
| `bees.rainEffort` | number | `0.4` | 0…1 | Rain adjustment to food gathering | Поправка на сбор корма в дождь |
| `bees.storage` | number | `132.0` | 12…4096 | Maximum colony food store | Вместимость запаса пищи семьи |
| `bees.swarmCooldownDays` | integer | `12` | 1…365 | Swarming cooldown in days | Пауза между роениями в сутках |
| `bees.swarmReserve` | number | `48.0` | 24…4096 | Minimum food reserve for swarming | Минимальный запас пищи для роения |
| `bees.upkeep` | number | `0.56` | 0.01…8 | Food consumed per worker per 2,400 ecological ticks at full effort | Расход на пчелу за 2 400 тиков модели при полной активности |
| `bees.winterEffort` | number | `0.06` | 0…1 | Winter food expenditure factor | Коэффициент зимнего расхода корма |
| `budget.chunkVisits` | integer | `12` | 1…48 | Chunk visit budget per normal tick | Бюджет чанков за обычный тик |
| `budget.fastChunkVisits` | integer | `32` | 1…96 | Chunk visit budget at accelerated speed | Бюджет чанков при ускорении |
| `budget.fastFoliageEdits` | integer | `384` | 1…4096 | Seasonal foliage edit budget at accelerated speed | Бюджет изменений листвы при ускорении |
| `budget.foliageEdits` | integer | `48` | 1…4096 | Seasonal foliage edit budget per normal tick | Бюджет изменений листвы за обычный тик |
| `budget.snowEdits` | integer | `384` | 1…4096 | Surface snow and ice change budget | Бюджет изменений поверхностного снега и льда |
| `budget.weatherEdits` | integer | `160` | 1…4096 | Weather block change budget per tick | Бюджет изменений блоков погодой за тик |
| `budget.weatherSamples` | integer | `1024` | 1…4096 | Weather sample budget per tick | Бюджет проб погоды за тик |
| `climate.altitudeCooling` | number | `0.095` | 0…1 | Cooling per block above sea level | Охлаждение на блок выше уровня моря |
| `climate.temperatureOffset` | number | `0.0` | -50…50 | Temperature offset in model degrees Celsius | Поправка к температуре модели в °C |
| `fire.durationTicks` | integer | `160` | 20…24000 | Duration of a burning plant in ticks | Длительность горения растения в тиках |
| `fire.ignition` | boolean | `true` | true / false | Allow new ecological fires | Разрешить новые лесные пожары TerraVita |
| `fire.spreadRate` | number | `1.0` | 0…10 | Fire spread probability multiplier | Множитель вероятности распространения огня |
| `health.beetleRadius` | integer | `12` | 1…48 | Bark beetle spread radius in blocks | Радиус распространения короеда в блоках |
| `health.beetleRisk` | number | `1.0` | 0…10 | Bark beetle infection and spread multiplier | Риск заражения и распространения короеда |
| `health.diseaseRate` | number | `1.0` | 0…10 | Disease progression multiplier in damp conditions | Скорость развития болезней при сырости |
| `litter.canopyMeltFraction` | number | `0.0625` | 0…1 | Fraction of a litter unit per canopy snow layer melted | Доля единицы опада за растаявший на кроне слой снега |
| `litter.nutrients` | number | `0.0045` | 0…0.05 | Nutrients per unit of decomposed leaf litter | Питание от единицы перегнившего опада |
| `litter.organicMatter` | number | `0.014` | 0…0.05 | Organic matter per unit of decomposed leaf litter | Органика от единицы перегнившего опада |
| `plants.herbStressDays` | integer | `2` | 1…365 | Stress limit for herbs in days | Порог стресса для трав в сутках |
| `plants.perChunk` | integer | `26` | 1…256 | Limit new plantings and germination by roots per chunk | Предел корней для новых посадок и всходов в чанке |
| `plants.pioneers` | boolean | `true` | true / false | Allow spontaneous colonisation of empty ground | Заселять свободные участки |
| `plants.reproduction` | boolean | `true` | true / false | Allow plants to produce seed batches | Разрешить растениям выпускать семена |
| `plants.treeSpacing` | integer | `5` | 1…16 | Minimum distance between tree roots in blocks | Минимальное расстояние между корнями деревьев в блоках |
| `rivers.bankCooldownDays` | integer | `3` | 1…365 | Days between bank changes in one chunk | Пауза между размывами в чанке в сутках |
| `rivers.depositionDistance` | integer | `64` | 1…1024 | Travel distance after which deposition is attempted even in fast water | Путь до попытки осаждения даже в быстром потоке |
| `rivers.depositionSpeed` | number | `0.42` | 0…32 | Deposit below this mean current speed | Осаждать при средней скорости ниже порога |
| `rivers.erosion` | boolean | `true` | true / false | Allow new riverbank erosion | Разрешить новое размывание берегов |
| `rivers.erosionSpeed` | number | `0.48` | 0…32 | Minimum local current speed for erosion | Нижний порог скорости течения для размыва |
| `rivers.flowSamplesPerTick` | integer | `12` | 1…128 | Shared Dynamic Waters sample budget per tick | Общий лимит запросов течения за тик |
| `seeds.herbRiverBatch` | integer | `3` | 0…128 | River batch size for herbs | Семян в речной партии трав |
| `seeds.landAttempts` | integer | `4` | 0…32 | Land dispersal attempts per release | Попытки распространения по суше за один сброс |
| `seeds.lifetimeDays` | integer | `12` | 1…365 | Seed lifetime in days | Срок жизни семян в сутках |
| `seeds.lotsPerChunk` | integer | `48` | 1…256 | Maximum separate seed lots per chunk | Максимум отдельных партий семян в чанке |
| `seeds.treeRiverBatch` | integer | `10` | 0…128 | River batch size for trees | Семян в речной партии деревьев |
| `soil.decompositionRate` | number | `0.012` | 0…1 | Daily exponential organic matter decomposition rate | Суточный коэффициент разложения органики |
| `soil.nutrientReturn` | number | `0.55` | 0…1 | Decomposed fraction converted to nutrients | Доля разложившейся органики, переходящая в питание |
| `soil.phRecovery` | number | `0.035` | 0…1 | Daily exponential pH recovery rate | Суточный коэффициент возврата к исходному pH |
| `soil.rainMoisture` | number | `0.24` | 0…1 | Rain contribution to equilibrium moisture | Прибавка к равновесной влажности от дождя |
| `soil.successionRate` | number | `1.0` | 0…16 | Habitat succession speed multiplier | Множитель скорости сукцессии |
| `trees.adoptNatural` | boolean | `true` | true / false | Discover existing trees automatically | Автоматически распознавать деревья |
| `trees.growthRate` | number | `1.0` | 0…16 | Tree energy gain multiplier, zero suspends growth | Множитель роста деревьев, ноль приостанавливает рост |
| `trees.maxBonusLogs` | integer | `3` | 0…16 | Extra logs when the base is harvested | Предел дополнительных брёвен при рубке основания |
| `trees.maxFallenLogs` | integer | `12` | 0…32 | Maximum fallen trunk length in blocks | Предельная длина упавшего ствола в блоках |
| `trees.rootingTicks` | integer | `60` | 1…24000 | Minimum ticks before the first log | Минимум тиков до первого бревна |
| `trees.seedlingStressDays` | integer | `5` | 1…365 | Days of accumulated stress a seedling can survive | Порог стресса для саженца в сутках |
| `trees.stepTicks` | integer | `40` | 1…24000 | Minimum ticks between growth steps on planted trees | Минимум тиков между шагами роста посаженных деревьев |
| `trees.stressDays` | integer | `12` | 1…365 | Stress limit for established trees in days | Порог стресса для дерева в сутках |
| `wood.decayRate` | number | `1.0` | 0…16 | Deadwood decomposition speed multiplier | Скорость разложения валежника |
| `wood.fungalBoost` | number | `2.6` | 1…16 | Extra decay multiplier when fungi are present | Множитель разложения при наличии грибов |

`bees.storage` must cover both `bees.broodReserve` and `bees.swarmReserve`. Lowering a population or planting limit affects future decisions. Already planted trees keep their inherited size.

Значение `bees.storage` должно быть не меньше обоих резервов `bees.broodReserve` и `bees.swarmReserve`. Снижение лимита численности или посадок действует на последующие решения. Ранее посаженные деревья сохраняют унаследованные размеры.
