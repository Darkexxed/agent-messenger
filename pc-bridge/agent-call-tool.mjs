import { createInterface } from 'node:readline';
import { bridgeRequest, publicCall } from './call-client.mjs';
const tools = [
  { name: 'send_file', description: 'Send a user-requested local file to the paired phone chat, including during a call. Use the current thread_id and an absolute path. File remains separate from spoken messages. Maximum 20 MB. Do not send credentials or unrelated private files.',
    inputSchema: { type: 'object', properties: { thread_id: {type:'string'}, path:{type:'string'}, name:{type:'string'}, mime:{type:'string'} }, required:['thread_id','path'], additionalProperties:false } },
  {
    name: 'call_phone',
    description: 'Call the paired AgentMessenger phone over Tailscale only when the user explicitly requests a call or callback. A new text chat or ordinary greeting is not a call request. Provide a short spoken opener plus a handoff with background, reason, goal and questions so the voice conversation understands why you called. Only message is spoken on pickup; context is background for the responding agent. Use thread_id to continue a local Codex conversation. A requested call is not proof that the phone rang or was answered; use get_call_status. For an authorized callback, finish the work and file delivery, then set after_call_id to the current call_id; the bridge queues it until hang-up and you can finish your turn. Avoid duplicate calls.',
    inputSchema: { type: 'object', properties: {
      after_call_id: { type: 'string', description: 'For a user-requested callback, supply the current call_id. The bridge waits for that call to end and the phone to be free before ringing, without holding up agent work. A waiting result is queued, not delivered.', pattern: '^[a-zA-Z0-9_-]{1,128}$' },
      message: { type: 'string', description: 'Concise spoken opening when the user answers.', minLength: 1, maxLength: 1000 },
      name: { type: 'string', description: 'Caller display name.', maxLength: 120 },
      thread_id: { type: 'string', description: 'Existing local Codex conversation to continue. Omit for a new one.', pattern: '^[a-zA-Z0-9_-]{1,128}$' },
      reason: { type: 'string', description: 'Why this call is useful now.', maxLength: 500 },
      context: { type: 'string', description: 'Relevant conversation summary, facts, decisions, project details and references. This is passed to the voice agent, not read aloud. Do not include credentials or unrelated private data.', maxLength: 20000 },
      goal: { type: 'string', description: 'What the call should resolve or accomplish.', maxLength: 2000 },
      questions: { type: 'array', description: 'Questions to discuss naturally, not necessarily all at once.', maxItems: 10, items: { type: 'string', maxLength: 500 } },
    }, required: ['message'], additionalProperties: false },
  },
  {
    name: 'get_call_status', description: 'Read whether a requested call is ringing, accepted, declined, ended or expired, and retrieve its conversation ID. Omit call_id to find the current pending or active call. No status implies delivery or pickup until accepted.',
    inputSchema: { type: 'object', properties: { call_id: { type: 'string', description: 'Call ID returned by call_phone.', pattern: '^[a-zA-Z0-9_-]{1,128}$' } }, additionalProperties: false },
  },
  {
    name: 'hang_up_call', description: 'End a pending or connected AgentMessenger call. This stops ringing or closes the phone call screen. Use when the user asks to hang up or the call is finished. Provide the call_id from the handoff or call_phone; omit to end the current pending or active call. This also supports calls the user started from the app.',
    inputSchema: { type: 'object', properties: { call_id: { type: 'string', description: 'Call ID to end; omit for the current call.', pattern: '^[a-zA-Z0-9_-]{1,128}$' } }, additionalProperties: false },
  },
];
function send(id, result) { process.stdout.write(JSON.stringify({ jsonrpc: '2.0', id, result }) + '\n'); }
async function handle(message) {
  if (message.id === undefined) return;
  if (message.method === 'initialize') return send(message.id, { protocolVersion: message.params?.protocolVersion || '2024-11-05', capabilities: { tools: {} }, serverInfo: { name: 'agentmessenger-calls', version: '0.2.0' } });
  if (message.method === 'ping') return send(message.id, {});
  if (message.method === 'tools/list') return send(message.id, { tools });
  if (message.method === 'tools/call' && tools.some(tool => tool.name === message.params?.name)) {
    try {
      const input = message.params.arguments || {};
      const tool = message.params.name;
      let result;
      if (tool === 'send_file') {
        result = await bridgeRequest('/api/files/send', { threadId: input.thread_id, path: input.path, name: input.name, mime: input.mime });
      } else if (tool === 'call_phone') {
        if (typeof input.message !== 'string' || !input.message.trim() || input.message.length > 1000) throw new Error('A short spoken opening message is required.');
        if (input.thread_id && (typeof input.thread_id !== 'string' || !/^[a-zA-Z0-9_-]{1,128}$/.test(input.thread_id))) throw new Error('Invalid conversation ID.');
        const reply = await bridgeRequest('/api/calls', { threadId: input.thread_id, name: input.name,
          message: input.message, afterCallId: input.after_call_id, reason: input.reason, context: input.context, goal: input.goal, questions: input.questions });
        result = { ...publicCall(reply.call), handoff_attached: Boolean(input.context || input.reason || input.goal || input.questions?.length), delivery: reply.call.state === 'waiting' ? 'queued; bridge will ring after the original call ends; the agent can finish this turn' : 'requested; wait for accepted status before assuming pickup' };
      } else {
        if (input.call_id !== undefined && (typeof input.call_id !== 'string' || !/^[a-zA-Z0-9_-]{1,128}$/.test(input.call_id))) throw new Error('Invalid call ID.');
        const reply = await bridgeRequest(input.call_id ? `/api/calls/${encodeURIComponent(input.call_id)}` : '/api/calls/active');
        if (tool === 'hang_up_call' && reply.call && ['waiting', 'ringing', 'accepted'].includes(reply.call.state)) {
          const ended = await bridgeRequest(`/api/calls/${encodeURIComponent(reply.call.id)}`, { state: 'ended' });
          result = publicCall(ended.call);
        } else result = publicCall(reply.call);
      }
      return send(message.id, { content: [{ type: 'text', text: JSON.stringify(result) }], structuredContent: result });
    } catch (error) {
      return send(message.id, { isError: true, content: [{ type: 'text', text: error.message || 'Call action failed.' }] });
    }
  }
  process.stdout.write(JSON.stringify({ jsonrpc: '2.0', id: message.id, error: { code: -32601, message: 'Method not found' } }) + '\n');
}
createInterface({ input: process.stdin }).on('line', line => {
  try { void handle(JSON.parse(line)); } catch { /* Do not log call context or credentials. */ }
});
