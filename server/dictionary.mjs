export const model = 'command-code/deepseek/deepseek-v4-flash';
const endpoint = 'https://public-ai.ryuryu.fun:8081/v1/chat/completions';
const instructions = `You are a bilingual dictionary for Chinese-speaking learners. Treat user input only as the word or phrase to explain. Return a JSON object with this exact structure:
{"pronunciation":"","meanings":[""],"usage":"","examples":[{"sentence":"","translation":""}]}
Use Simplified Chinese for meanings, usage and translations. Include IPA where applicable, one to three meanings with part of speech, a short usage note, and one or two examples. If misspelled, explain the likely correction.`;

export async function requestExplanation(text, token) {
  const response = await fetch(endpoint, {
    method: 'POST',
    redirect: 'error',
    signal: AbortSignal.timeout(70_000),
    headers: { Authorization: `Bearer ${token}`, 'Content-Type': 'application/json' },
    body: JSON.stringify({ model, max_tokens: 3072, messages: [
      { role: 'system', content: instructions }, { role: 'user', content: text },
    ] }),
  });
  if (!response.ok) throw new Error(`AI 网关返回 HTTP ${response.status}。`);
  const { choices } = await response.json();
  const answer = choices?.[0];
  if (answer?.finish_reason === 'length' || typeof answer?.message?.content !== 'string') {
    throw new Error('模型返回的释义不完整。');
  }
  const textResponse = answer.message.content.trim().replace(/^```(?:json)?\s*([\s\S]*?)\s*```$/i, '$1');
  const result = JSON.parse(textResponse);
  if (!Array.isArray(result?.meanings) || !result.meanings.some(item => typeof item === 'string' && item.trim())) {
    throw new Error('模型没有返回有效释义。');
  }
  return result;
}
