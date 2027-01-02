package com.dailydraft.app.domain.model

import kotlinx.serialization.Serializable

@Serializable
enum class SkillPillar(
    val displayLabel: String,
    val reinforcementTipZh: String,
) {
    VOCABULARY(
        displayLabel = "Vocabulary",
        reinforcementTipZh = "加強學術語境用字與固定搭配詞，複習錯題中的同義替換與常見搭配。",
    ),
    GRAMMAR(
        displayLabel = "Grammar",
        reinforcementTipZh = "聚焦複合句結構、時態一致與修飾語位置，重看錯題句型拆解。",
    ),
    PARAPHRASING(
        displayLabel = "Paraphrasing",
        reinforcementTipZh = "練習在不改變語氣與核心語意的前提下，靈活轉換句構與近義詞。",
    ),
    READING(
        displayLabel = "Reading",
        reinforcementTipZh = "先抓段落主旨與作者態度，再回頭核對關鍵細節與推論依據。",
    ),
    TRANSLATION(
        displayLabel = "Translation",
        reinforcementTipZh = "先確保中文核心語意完整傳達，再微調學術用詞與句子銜接。",
    ),
    ;

    companion object {
        fun fromCategory(category: QuestionCategory): SkillPillar =
            when (category) {
                QuestionCategory.VOCABULARY -> VOCABULARY
                QuestionCategory.GRAMMAR -> GRAMMAR
                QuestionCategory.PARAPHRASING -> PARAPHRASING
                QuestionCategory.READING -> READING
            }
    }
}

@Serializable
enum class FocusArea(
    val pillar: SkillPillar,
    val displayLabel: String,
    val reinforcementTipZh: String,
) {
    ACADEMIC_COLLOCATIONS(
        pillar = SkillPillar.VOCABULARY,
        displayLabel = "Academic Collocations",
        reinforcementTipZh = "整理動詞與名詞的學術固定搭配，避免中式直譯組合。",
    ),
    CONTEXT_NUANCE(
        pillar = SkillPillar.VOCABULARY,
        displayLabel = "Context Nuance",
        reinforcementTipZh = "注意近義詞在語氣強弱、褒貶與語境中的細微差異。",
    ),
    WORD_FORMATION(
        pillar = SkillPillar.VOCABULARY,
        displayLabel = "Word Formation",
        reinforcementTipZh = "留意詞性轉換與字首字尾變化，確認空格所需詞類。",
    ),
    COMPLEX_CLAUSES(
        pillar = SkillPillar.GRAMMAR,
        displayLabel = "Complex Clauses",
        reinforcementTipZh = "拆解關係子句、名詞子句與分詞構句的主詞與連接詞。",
    ),
    TENSE_AND_ASPECT(
        pillar = SkillPillar.GRAMMAR,
        displayLabel = "Tense & Aspect",
        reinforcementTipZh = "對照時間線與語境線索，確認完成式、進行式與被動語態。",
    ),
    AGREEMENT_AND_MODIFIERS(
        pillar = SkillPillar.GRAMMAR,
        displayLabel = "Agreement & Modifiers",
        reinforcementTipZh = "檢查主動詞單複數一致、比較結構與修飾語指代對象。",
    ),
    SYNONYM_PRECISION(
        pillar = SkillPillar.PARAPHRASING,
        displayLabel = "Synonym Precision",
        reinforcementTipZh = "辨別選項是否真正保留原句程度與範圍，避免過度延伸或縮小語意。",
    ),
    SENTENCE_TRANSFORMATION(
        pillar = SkillPillar.PARAPHRASING,
        displayLabel = "Sentence Transformation",
        reinforcementTipZh = "練習主被動、因果與讓步句型互換，保持邏輯關係一致。",
    ),
    REGISTER_AND_TONE(
        pillar = SkillPillar.PARAPHRASING,
        displayLabel = "Register & Tone",
        reinforcementTipZh = "分辨正式學術語氣與口語表達，確保改寫後的語域貼合 IELTS Academic。",
    ),
    MAIN_IDEA_AND_PURPOSE(
        pillar = SkillPillar.READING,
        displayLabel = "Main Idea & Purpose",
        reinforcementTipZh = "從首尾句與轉折詞歸納段落核心論點，避免被單一細節分散注意。",
    ),
    INFERENCE_AND_ATTITUDE(
        pillar = SkillPillar.READING,
        displayLabel = "Inference & Attitude",
        reinforcementTipZh = "從限定詞與語氣詞推敲作者立場，只選有文本線索支持的推論。",
    ),
    DETAIL_AND_EVIDENCE(
        pillar = SkillPillar.READING,
        displayLabel = "Detail & Evidence",
        reinforcementTipZh = "回文定位關鍵事實與條件限制，小心偷換概念或絕對化字眼。",
    ),
    CORE_MEANING_ACCURACY(
        pillar = SkillPillar.TRANSLATION,
        displayLabel = "Core Meaning Accuracy",
        reinforcementTipZh = "動筆前先拆出中文句子的主旨、因果與轉折，避免漏譯或語意偏移。",
    ),
    NATURAL_ACADEMIC_PHRASING(
        pillar = SkillPillar.TRANSLATION,
        displayLabel = "Natural Academic Phrasing",
        reinforcementTipZh = "參考範文的高頻學術片語與動詞搭配，讓英文表達更地道精準。",
    ),
    TRANSLATION_GRAMMAR_STRUCTURE(
        pillar = SkillPillar.TRANSLATION,
        displayLabel = "Grammar & Structure",
        reinforcementTipZh = "譯完後快速檢查時態、冠詞、連接詞與子句結構是否通順完整。",
    ),
    ;

    companion object {
        val mcqEntries: List<FocusArea> = entries.filter { it.pillar != SkillPillar.TRANSLATION }
        val translationEntries: List<FocusArea> = entries.filter { it.pillar == SkillPillar.TRANSLATION }

        fun entriesForCategory(category: QuestionCategory): List<FocusArea> {
            val targetPillar = SkillPillar.fromCategory(category)
            return entries.filter { it.pillar == targetPillar }
        }

        fun fromNameForCategoryOrNull(
            raw: String?,
            category: QuestionCategory,
        ): FocusArea? {
            val normalized = raw?.trim().orEmpty()
            if (normalized.isEmpty()) return null
            val targetPillar = SkillPillar.fromCategory(category)
            return entries.firstOrNull { it.name == normalized && it.pillar == targetPillar }
        }

        fun fromNameForTranslationOrNull(raw: String?): FocusArea? {
            val normalized = raw?.trim().orEmpty()
            if (normalized.isEmpty()) return null
            return translationEntries.firstOrNull { it.name == normalized }
        }
    }
}
