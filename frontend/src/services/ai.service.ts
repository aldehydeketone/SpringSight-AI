import api from '../lib/api';
import { AiAnalysisRequest, RootCauseResponse } from '../types';

export const AiService = {
  async analyzeRootCause(request: AiAnalysisRequest): Promise<RootCauseResponse> {
    const response = await api.post<RootCauseResponse>('/api/ai/root-cause', request);
    return response.data;
  },
  async askAssistant(
    message: string,
    history: Array<{ sender: 'user' | 'assistant'; content: string }> = [],
  ): Promise<string> {
    const response = await api.post<{ reply: string }>('/api/ai/chat', {
      message,
      history: history.slice(-10).map(({ sender, content }) => ({
        role: sender,
        content,
      })),
    });
    return response.data.reply;
  },
};
