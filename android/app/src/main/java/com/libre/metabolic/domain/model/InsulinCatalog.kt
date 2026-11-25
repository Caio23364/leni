package com.libre.metabolic.domain.model

enum class InsulinCategory(val labelPt: String, val labelEn: String) {
    BASAL("Basal (Intermediária / Longa / Ultralonga / Semanal)", "Basal (Intermediate / Long / Ultra-Long / Weekly)"),
    RAPID("Rápida / Ultrarrápida (Bolus / Prandial)", "Rapid / Ultra-Rapid (Bolus / Mealtime)"),
    PREMIXED("Pré-Misturada (Bifásica)", "Premixed (Biphasic)")
}

data class InsulinCatalogEntry(
    val id: String,
    val category: InsulinCategory,
    val subCategory: String,
    val activeIngredient: String,
    val brands: List<String>,
    val onsetLabel: String,
    val peakLabel: String,
    val durationLabel: String,
    val onsetMinutes: Int,
    val peakMinutes: Int,
    val durationMinutes: Int,
    val bolusDiaMinutes: Int = durationMinutes,
    val rapidFraction: Double = 1.0,
    val defaultContainerUnits: Double = 300.0,
    val defaultContainerLabel: String = "Caneta 3 mL (300U)",
    val clinicalNotes: String
) {
    val displayName: String
        get() = "${brands.joinToString(" / ")} ($activeIngredient)"

    val primaryBrand: String
        get() = brands.firstOrNull() ?: activeIngredient

    val searchableText: String = buildString {
        append(subCategory).append(' ')
        append(activeIngredient).append(' ')
        append(brands.joinToString(" ")).append(' ')
        append(clinicalNotes)
    }.lowercase()
}

object InsulinCatalog {

    val entries: List<InsulinCatalogEntry> = listOf(
        // 1. Insulinas Basais
        InsulinCatalogEntry(
            id = "basal_nph",
            category = InsulinCategory.BASAL,
            subCategory = "Ação Intermediária",
            activeIngredient = "Insulina Humana NPH",
            brands = listOf("Humulin N", "Novolin N", "Biohulin N", "Gensulin N"),
            onsetLabel = "1 a 2 horas",
            peakLabel = "4 a 12 horas",
            durationLabel = "14 a 18 horas (até 24h)",
            onsetMinutes = 90,
            peakMinutes = 480,
            durationMinutes = 16 * 60,
            rapidFraction = 0.0,
            defaultContainerUnits = 1000.0,
            defaultContainerLabel = "Frasco/Ampola 10 mL (1000U) / Caneta 300U",
            clinicalNotes = "Aspecto turvo/leitoso (precisa homogeneizar suavemente antes de aplicar). Possui pico pronunciado, exigindo lanches intermediários para evitar hipoglicemia noturna. Disponível no SUS."
        ),
        InsulinCatalogEntry(
            id = "basal_glargina_u100",
            category = InsulinCategory.BASAL,
            subCategory = "Ação Longa",
            activeIngredient = "Glargina (U100)",
            brands = listOf("Lantus", "Basaglar", "Semglee", "Zulrik"),
            onsetLabel = "1 a 3 horas",
            peakLabel = "Sem pico (platô estável)",
            durationLabel = "20 a 24 horas",
            onsetMinutes = 120,
            peakMinutes = 0,
            durationMinutes = 24 * 60,
            rapidFraction = 0.0,
            defaultContainerUnits = 300.0,
            defaultContainerLabel = "Caneta 3 mL (300U)",
            clinicalNotes = "Aspecto límpido. Precipita no tecido subcutâneo formando microdepósitos de liberação lenta. Aplicada 1x ao dia no mesmo horário."
        ),
        InsulinCatalogEntry(
            id = "basal_detemir",
            category = InsulinCategory.BASAL,
            subCategory = "Ação Longa",
            activeIngredient = "Detemir",
            brands = listOf("Levemir"),
            onsetLabel = "1 a 3 horas",
            peakLabel = "Mínimo / discreto (6 a 8h)",
            durationLabel = "16 a 24 horas",
            onsetMinutes = 120,
            peakMinutes = 420,
            durationMinutes = 20 * 60,
            rapidFraction = 0.0,
            defaultContainerUnits = 300.0,
            defaultContainerLabel = "Caneta 3 mL (300U)",
            clinicalNotes = "Liga-se à albumina sanguínea para retardar sua ação. Em doses menores, pode exigir aplicação 2x ao dia. Associada a menor ganho de peso."
        ),
        InsulinCatalogEntry(
            id = "basal_glargina_u300",
            category = InsulinCategory.BASAL,
            subCategory = "Ação Ultralonga",
            activeIngredient = "Glargina (U300)",
            brands = listOf("Toujeo"),
            onsetLabel = "6 horas",
            peakLabel = "Sem pico (ultraestável)",
            durationLabel = "Até 36 horas",
            onsetMinutes = 360,
            peakMinutes = 0,
            durationMinutes = 36 * 60,
            rapidFraction = 0.0,
            defaultContainerUnits = 450.0,
            defaultContainerLabel = "Caneta 1,5 mL (450U)",
            clinicalNotes = "Versão 3x mais concentrada da glargina. Liberação ainda mais lenta e uniforme que a U100, com menor risco de hipoglicemia noturna."
        ),
        InsulinCatalogEntry(
            id = "basal_degludeca",
            category = InsulinCategory.BASAL,
            subCategory = "Ação Ultralonga",
            activeIngredient = "Degludeca (U100 / U200)",
            brands = listOf("Tresiba"),
            onsetLabel = "1 a 2 horas",
            peakLabel = "Sem pico (plano)",
            durationLabel = "Mais de 42 horas",
            onsetMinutes = 90,
            peakMinutes = 0,
            durationMinutes = 42 * 60,
            rapidFraction = 0.0,
            defaultContainerUnits = 300.0,
            defaultContainerLabel = "Caneta 3 mL (300U U100 / 600U U200)",
            clinicalNotes = "Forma multi-hexâmeros solúveis no subcutâneo. Permite flexibilidade de horário (pode variar o horário entre dias, respeitando intervalo mínimo de 8h)."
        ),
        InsulinCatalogEntry(
            id = "basal_icodec",
            category = InsulinCategory.BASAL,
            subCategory = "Ação Semanal (Nova geração)",
            activeIngredient = "Icodec",
            brands = listOf("Awiqli"),
            onsetLabel = "~6 horas",
            peakLabel = "Discreto (2 a 4 dias)",
            durationLabel = "7 dias (168h)",
            onsetMinutes = 360,
            peakMinutes = 4320,
            durationMinutes = 168 * 60,
            rapidFraction = 0.0,
            defaultContainerUnits = 700.0,
            defaultContainerLabel = "Caneta Semanal (700U/mL)",
            clinicalNotes = "Insulina basal de aplicação 1 vez por semana, aprovada inclusive no Brasil/Anvisa para DM1 e DM2. Duração total: 7 dias."
        ),

        // 2. Insulinas Rápidas e Ultrarrápidas
        InsulinCatalogEntry(
            id = "rapid_regular",
            category = InsulinCategory.RAPID,
            subCategory = "Ação Rápida (Curta)",
            activeIngredient = "Insulina Humana Regular",
            brands = listOf("Humulin R", "Novolin R", "Biohulin R"),
            onsetLabel = "30 a 60 minutos",
            peakLabel = "2 a 4 horas",
            durationLabel = "6 a 8 horas",
            onsetMinutes = 30,
            peakMinutes = 180,
            durationMinutes = 360,
            rapidFraction = 1.0,
            defaultContainerUnits = 1000.0,
            defaultContainerLabel = "Frasco/Ampola 10 mL (1000U) / Caneta 300U",
            clinicalNotes = "Idêntica à insulina humana (aspecto límpido). Deve ser aplicada 30 min antes da refeição. Por durar até 8h, pode causar hipoglicemia tardia entre refeições. Disponível no SUS."
        ),
        InsulinCatalogEntry(
            id = "rapid_lispro",
            category = InsulinCategory.RAPID,
            subCategory = "Análogo Ultrarrápido",
            activeIngredient = "Lispro",
            brands = listOf("Humalog", "Admelog"),
            onsetLabel = "5 a 15 minutos",
            peakLabel = "45 a 90 minutos",
            durationLabel = "3 a 5 horas",
            onsetMinutes = 10,
            peakMinutes = 65,
            durationMinutes = 240,
            rapidFraction = 1.0,
            defaultContainerUnits = 300.0,
            defaultContainerLabel = "Caneta 3 mL (300U)",
            clinicalNotes = "Aspecto límpido. Aplicada imediatamente antes (0 a 15 min) ou logo após a refeição."
        ),
        InsulinCatalogEntry(
            id = "rapid_lyumjev",
            category = InsulinCategory.RAPID,
            subCategory = "Análogo Ultra-acelerado",
            activeIngredient = "Lispro Ultra-acelerada",
            brands = listOf("Lyumjev"),
            onsetLabel = "~2 minutos",
            peakLabel = "45 a 60 minutos",
            durationLabel = "3 a 5 horas",
            onsetMinutes = 2,
            peakMinutes = 50,
            durationMinutes = 210,
            rapidFraction = 1.0,
            defaultContainerUnits = 300.0,
            defaultContainerLabel = "Caneta 3 mL (300U)",
            clinicalNotes = "Formulação ultra-acelerada da lispro com início em ~2 min para cobertura prandial imediata."
        ),
        InsulinCatalogEntry(
            id = "rapid_asparte",
            category = InsulinCategory.RAPID,
            subCategory = "Análogo Ultrarrápido",
            activeIngredient = "Asparte",
            brands = listOf("NovoRapid", "Trurapi"),
            onsetLabel = "5 a 15 minutos",
            peakLabel = "1 a 2 horas",
            durationLabel = "3 a 5 horas",
            onsetMinutes = 10,
            peakMinutes = 90,
            durationMinutes = 240,
            rapidFraction = 1.0,
            defaultContainerUnits = 300.0,
            defaultContainerLabel = "Caneta 3 mL (300U)",
            clinicalNotes = "Aspecto límpido. Aplicada imediatamente antes de comer. Amplamente aprovada e estudada para bombas de infusão e gestantes."
        ),
        InsulinCatalogEntry(
            id = "rapid_glulisina",
            category = InsulinCategory.RAPID,
            subCategory = "Análogo Ultrarrápido",
            activeIngredient = "Glulisina",
            brands = listOf("Apidra"),
            onsetLabel = "5 a 15 minutos",
            peakLabel = "45 a 90 minutos",
            durationLabel = "3 a 5 horas",
            onsetMinutes = 10,
            peakMinutes = 65,
            durationMinutes = 240,
            rapidFraction = 1.0,
            defaultContainerUnits = 300.0,
            defaultContainerLabel = "Caneta 3 mL (300U)",
            clinicalNotes = "Não contém zinco (usa polissorbato 20), favorecendo dissociação rápida e absorção ágil mesmo com maior tecido adiposo."
        ),
        InsulinCatalogEntry(
            id = "rapid_fiasp",
            category = InsulinCategory.RAPID,
            subCategory = "Ultrarrápida de 2ª Geração",
            activeIngredient = "Fast Asparte (Asparte + Niacinamida)",
            brands = listOf("Fiasp"),
            onsetLabel = "2 a 5 minutos",
            peakLabel = "45 a 90 minutos",
            durationLabel = "3 a 5 horas",
            onsetMinutes = 3,
            peakMinutes = 60,
            durationMinutes = 210,
            rapidFraction = 1.0,
            defaultContainerUnits = 300.0,
            defaultContainerLabel = "Caneta 3 mL (300U)",
            clinicalNotes = "Contém vitamina B3 (niacinamida) para absorção inicial ultrarrápida. Pode ser aplicada na hora da refeição ou até 20 min após o início."
        ),
        InsulinCatalogEntry(
            id = "rapid_afrezza",
            category = InsulinCategory.RAPID,
            subCategory = "Inalável Ultrarrápida",
            activeIngredient = "Insulina Humana Tecnosfera",
            brands = listOf("Afrezza"),
            onsetLabel = "Imediato (< 5 min)",
            peakLabel = "12 a 20 minutos",
            durationLabel = "1,5 a 3 horas",
            onsetMinutes = 2,
            peakMinutes = 15,
            durationMinutes = 150,
            rapidFraction = 1.0,
            defaultContainerUnits = 360.0,
            defaultContainerLabel = "Cartuchos Inaláveis",
            clinicalNotes = "Pó seco inalado pelos pulmões (ação mais rápida e curta disponível). CONTRAINDICADA para asmáticos, fumantes ou DPOC (exige espirometria prévia)."
        ),

        // 3. Insulinas Pré-Misturadas (Bifásicas)
        InsulinCatalogEntry(
            id = "mix_70_30",
            category = InsulinCategory.PREMIXED,
            subCategory = "Bifásica Humana 70/30",
            activeIngredient = "70% NPH + 30% Regular",
            brands = listOf("Humulin 70/30", "Novolin 70/30"),
            onsetLabel = "30 a 60 minutos",
            peakLabel = "Duplo (2–4h e 4–12h)",
            durationLabel = "14 a 18 horas",
            onsetMinutes = 30,
            peakMinutes = 180,
            durationMinutes = 16 * 60,
            bolusDiaMinutes = 360, // Regular rapid component DIA (6h)
            rapidFraction = 0.30,
            defaultContainerUnits = 300.0,
            defaultContainerLabel = "Caneta/Refil 3 mL (300U)",
            clinicalNotes = "Aplicar 30 min antes da refeição e homogeneizar suavemente antes do uso. Exige horários regulares de alimentação."
        ),
        InsulinCatalogEntry(
            id = "mix_novomix_30",
            category = InsulinCategory.PREMIXED,
            subCategory = "Bifásica Análoga 30/70",
            activeIngredient = "70% Asparte Protamina + 30% Asparte",
            brands = listOf("NovoMix 30"),
            onsetLabel = "5 a 15 minutos",
            peakLabel = "Duplo (1–2h e 4–12h)",
            durationLabel = "14 a 18 horas",
            onsetMinutes = 10,
            peakMinutes = 90,
            durationMinutes = 16 * 60,
            bolusDiaMinutes = 240, // Aspart rapid component DIA (4h)
            rapidFraction = 0.30,
            defaultContainerUnits = 300.0,
            defaultContainerLabel = "Caneta 3 mL (300U)",
            clinicalNotes = "Suspensão que deve ser homogeneizada suavemente antes do uso. Pode ser aplicada imediatamente antes da refeição."
        ),
        InsulinCatalogEntry(
            id = "mix_humalog_25",
            category = InsulinCategory.PREMIXED,
            subCategory = "Bifásica Análoga 25/75",
            activeIngredient = "75% Lispro Protamina + 25% Lispro",
            brands = listOf("Humalog Mix 25"),
            onsetLabel = "5 a 15 minutos",
            peakLabel = "Duplo (1–2h e 4–12h)",
            durationLabel = "14 a 18 horas",
            onsetMinutes = 10,
            peakMinutes = 90,
            durationMinutes = 16 * 60,
            bolusDiaMinutes = 240, // Lispro rapid component DIA (4h)
            rapidFraction = 0.25,
            defaultContainerUnits = 300.0,
            defaultContainerLabel = "Caneta 3 mL (300U)",
            clinicalNotes = "Aplicada logo antes das refeições principais (geralmente café da manhã e jantar). Homogeneizar antes do uso."
        ),
        InsulinCatalogEntry(
            id = "mix_humalog_50",
            category = InsulinCategory.PREMIXED,
            subCategory = "Bifásica Análoga 50/50",
            activeIngredient = "50% Lispro Protamina + 50% Lispro",
            brands = listOf("Humalog Mix 50"),
            onsetLabel = "5 a 15 minutos",
            peakLabel = "Duplo (1–2h e 4–12h)",
            durationLabel = "14 a 18 horas",
            onsetMinutes = 10,
            peakMinutes = 90,
            durationMinutes = 16 * 60,
            bolusDiaMinutes = 240, // Lispro rapid component DIA (4h)
            rapidFraction = 0.50,
            defaultContainerUnits = 300.0,
            defaultContainerLabel = "Caneta 3 mL (300U)",
            clinicalNotes = "Indicada para maior resistência insulínica pós-prandial que exige fração rápida maior (50%). Homogeneizar antes do uso."
        ),
        InsulinCatalogEntry(
            id = "mix_ryzodeg",
            category = InsulinCategory.PREMIXED,
            subCategory = "Coformulação Ultralonga + Ultrarrápida",
            activeIngredient = "70% Degludeca + 30% Asparte",
            brands = listOf("Ryzodeg"),
            onsetLabel = "15 minutos",
            peakLabel = "Pico único (Asparte em 1–2h)",
            durationLabel = "Mais de 42 horas",
            onsetMinutes = 15,
            peakMinutes = 90,
            durationMinutes = 42 * 60,
            bolusDiaMinutes = 240, // Aspart rapid component DIA (4h)
            rapidFraction = 0.30,
            defaultContainerUnits = 300.0,
            defaultContainerLabel = "Caneta 3 mL (300U)",
            clinicalNotes = "Única mistura com insulina ultralonga sem pico. Límpida (não precisa agitar) e evita picos basais tardios como a NPH."
        )
    )

    fun search(query: String, category: InsulinCategory? = null): List<InsulinCatalogEntry> {
        val base = if (category == null) entries else entries.filter { it.category == category }
        val q = query.trim().lowercase()
        if (q.isBlank()) return base
        val tokens = q.split(Regex("\\s+")).filter { it.isNotBlank() }
        return base.filter { entry -> tokens.all { tok -> tok in entry.searchableText } }
    }
}
