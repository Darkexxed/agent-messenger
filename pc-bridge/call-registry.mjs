import { randomUUID } from 'node:crypto';

export class CallRegistry {
  constructor(now = () => Date.now()) { this.now = now; this.calls = new Map(); }
  prune() {
    for (const [id, call] of this.calls) {
      if (call.expiresAt <= this.now() && ['waiting', 'ringing', 'accepted'].includes(call.state)) call.state = 'expired';
      if (call.expiresAt < this.now() - 3600000) this.calls.delete(id);
    }
  }
  create(body, outgoing = false) {
    this.prune();
    const waitId = outgoing ? null : body.afterCallId;
    if (waitId && (typeof waitId !== 'string' || !/^[a-zA-Z0-9_-]{1,128}$/.test(waitId))) throw new Error('Invalid original call ID.');
    if (waitId && [...this.calls.values()].some(call => call.afterCallId === waitId && ['waiting', 'ringing', 'accepted'].includes(call.state))) throw new Error('A callback is already queued or active for this call.');
    if (!waitId && [...this.calls.values()].some(call => ['ringing', 'accepted'].includes(call.state))) throw new Error('The phone already has a pending or active call.');
    if (body.threadId && !/^[a-zA-Z0-9_-]{1,128}$/.test(body.threadId)) throw new Error('Invalid conversation ID.');
    const text = (key, max) => {
      if (body[key] === undefined || body[key] === null) return '';
      if (typeof body[key] !== 'string' || body[key].length > max) throw new Error(`Invalid call ${key}; maximum ${max} characters.`);
      return body[key].trim();
    };
    const questions = body.questions || [];
    if (!Array.isArray(questions) || questions.length > 10 || questions.some(item => typeof item !== 'string' || item.length > 500)) throw new Error('Provide at most 10 questions, each under 500 characters.');
    const call = { id: randomUUID(), outgoing, threadId: body.threadId || null,
      name: (text('name', 120) === 'Codex' ? 'Agent' : text('name', 120)) || 'Agent', message: text('message', 1000) || 'Hello. Can we talk for a moment?',
      reason: text('reason', 500), context: text('context', 20000), goal: text('goal', 2000),
      questions: questions.map(item => item.trim()).filter(Boolean),
      state: waitId ? 'waiting' : outgoing ? 'accepted' : 'ringing', afterCallId: waitId || null, createdAt: this.now(), expiresAt: this.now() + (waitId ? 1800000 : 60000) };
    this.calls.set(call.id, call);
    return { ...call };
  }
  deliverWaiting() {
    this.prune();
    if (this.busy) return;
    const call = [...this.calls.values()].find(call => call.state === 'waiting' && !['ringing', 'accepted'].includes(this.calls.get(call.afterCallId)?.state));
    if (!call) return;
    call.state = 'ringing'; call.expiresAt = this.now() + 60000;
  }
  get waiting() { this.prune(); return [...this.calls.values()].some(call => call.state === 'waiting'); }
  pending() { this.prune(); return [...this.calls.values()].filter(call => call.state === 'ringing').map(call => ({ ...call })); }
  active() { this.prune(); const call = [...this.calls.values()].find(call => ['ringing', 'accepted'].includes(call.state)); return call ? { ...call } : null; }
  bindThread(id, threadId) {
    const call = this.calls.get(id);
    if (!call || call.state !== 'accepted') throw new Error('This call is no longer connected.');
    if (call.threadId && call.threadId !== threadId) throw new Error('The call belongs to a different conversation.');
    call.threadId = threadId;
  }
  get(id) { this.prune(); const call = this.calls.get(id); if (!call) throw new Error('Call not found.'); return { ...call }; }
  heartbeat(id) {
    this.prune();
    const call = this.calls.get(id);
    if (!call) throw new Error('Call not found.');
    // Only the phone's explicit heartbeat renews a live call. Status checks
    // by agents must not keep an abandoned call alive or revive an ended one.
    if (call.state === 'accepted') call.expiresAt = this.now() + 60000;
    return { ...call };
  }
  update(id, state) {
    this.prune();
    const call = this.calls.get(id);
    if (!call) throw new Error('Call not found.');
    if (!['accepted', 'declined', 'ended'].includes(state)) throw new Error('Invalid call state.');
    if (call.state === state) return { ...call };
    if (call.state === 'waiting' && state === 'ended') { call.state = 'ended'; return {...call}; }
    if (call.state === 'ringing' || (call.state === 'accepted' && state === 'ended')) {
      call.state = state;
      if (state === 'accepted') call.expiresAt = this.now() + 60000;
      return { ...call };
    }
    throw new Error('This call has already ended or expired.');
  }
  get busy() { this.prune(); return [...this.calls.values()].some(call => ['ringing', 'accepted'].includes(call.state)); }
}
