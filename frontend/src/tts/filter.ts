/**
 * TTS 文本预处理：过滤非语言标签 + 句子切分。
 *
 * 大模型在聊天中经常输出 *开心*、（叹气）、【动作】等非语言标签，
 * 这些内容不适合送 TTS 合成。本模块提供过滤和断句工具。
 */

/** 中文句末标点（自然断句点） */
const SENTENCE_END = /[。！？；\n]/g

/** 中文句中停顿标点（软断句点，文本超长时在此切分） */
const SOFT_BREAK = /[，、,]/g

// ────────────────────────────────────────
//  正则缓存（编译一次复用）
// ────────────────────────────────────────

/** *动作描述* 格式 */
const RE_ASTERISK = /\*[^*]+\*/g

/** （状态/动作）中文括号格式 */
const RE_FULLWIDTH_PAREN = /（[^）]+）/g

/** (状态/动作) 英文括号格式 */
const RE_HALFWIDTH_PAREN = /\([^)]+\)/g

/** 【状态/动作】中文方括号格式 */
const RE_BRACKET = /【[^】]+】/g

/** 半角方括号标记，如 [表情:xxx]；也覆盖乱码变体如 [è¡¨æƒ…:sad] */
const RE_SQUARE_TAG = /\[[^\]\n]{0,30}\]/g

/** emoji / 表情符号（TTS 无法朗读，会读成乱码） */
const RE_EMOJI = /[\u{1F000}-\u{1FAFF}\u{2600}-\u{27BF}\u{2B00}-\u{2BFF}\u{FE00}-\u{FE0F}\u{200D}]/gu

/**
 * 拉丁扩展字符（U+0080–U+024F）。
 * 典型乱码特征：UTF-8 字节被按 Latin-1/Windows-1252 误读时产生 è¡¨æƒ… 这类字符。
 * 纯中文对白不会合法使用这些字符，直接删除。
 */
const RE_MOJIBAKE = /[\u0080-\u024F]/g

/** 多个连续的波浪线 ~ */
const RE_WAVY = /～+/g

/** 多余空白字符 */
const RE_SPACES = /\s+/g

/** 连续多个相同标点合并为一个，如 。。。 → 。  ！！！ → ！ */
const RE_DUP_PUNCT = /([。！？；，、])\1+/g

// ────────────────────────────────────────
//  Public API
// ────────────────────────────────────────

/**
 * 过滤掉 AI 回复中的非语言标签。
 *
 * @example
 *   filterNonVerbal("*开心*你好呀！（摇尾巴）今天天气真好~")
 *   // → "你好呀！今天天气真好"
 */
export function filterNonVerbal(text: string): string {
  return text
    .replace(RE_SQUARE_TAG, '')
    .replace(RE_ASTERISK, '')
    .replace(RE_FULLWIDTH_PAREN, '')
    .replace(RE_HALFWIDTH_PAREN, '')
    .replace(RE_BRACKET, '')
    .replace(RE_EMOJI, '')
    .replace(RE_MOJIBAKE, '')
    .replace(RE_WAVY, '')
    .replace(RE_DUP_PUNCT, (_, p) => p)
    .replace(RE_SPACES, '')
    .trim()
}

/**
 * 从一段文本中提取所有**已完整**的句子。
 *
 * 只返回以 。！？；结束的完整句，不包含尾部未结束的片段。
 *
 * @example
 *   extractSentences("你好！今天天气怎么样？我很")
 *   // → ["你好！", "今天天气怎么样？"]
 */
export function extractSentences(text: string): string[] {
  const results: string[] = []
  const pattern = /([^。！？；\n]+[。！？；\n])/g
  let match: RegExpExecArray | null
  while ((match = pattern.exec(text)) !== null) {
    const sentence = match[1].trim()
    if (sentence) results.push(sentence)
  }
  return results
}

/**
 * 如果文本超出最大长度，尝试在软断句点处切分。
 *
 * 返回 { head, tail }，head 是可立即合成的短句，tail 为剩余部分。
 * 找不到软断句点时 tail 为空字符串。
 *
 * @param text 待切分的文本（不含标点结尾）
 * @param maxLen 最大允许长度（默认 50 字符）
 */
export function softBreakAt(text: string, maxLen = 50): { head: string; tail: string } {
  if (text.length <= maxLen) return { head: '', tail: '' }

  // 重置 regex lastIndex
  SOFT_BREAK.lastIndex = 0

  // 从后往前找最合适的逗号
  let bestIdx = -1
  let match: RegExpExecArray | null
  while ((match = SOFT_BREAK.exec(text)) !== null) {
    const idx = match.index
    if (idx <= maxLen && idx > 5) {
      bestIdx = idx
    }
  }

  if (bestIdx > 0) {
    return {
      head: text.slice(0, bestIdx + 1).trim(),
      tail: text.slice(bestIdx + 1).trim()
    }
  }

  return { head: '', tail: '' }
}
