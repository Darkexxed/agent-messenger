import { bridgeRequest, publicCall } from './call-client.mjs';
const values = {};
try {
  for (let index = 2; index < process.argv.length; index += 2) {
    const key = process.argv[index];
    if (!['--thread', '--message', '--name', '--reason', '--context', '--goal', '--questions'].includes(key) || !process.argv[index + 1]) throw new Error('Use --message, --thread, --name, --reason, --context, --goal or --questions (JSON array).');
    values[key.slice(2)] = process.argv[index + 1];
  }
  const result = await bridgeRequest('/api/calls', { threadId: values.thread, name: values.name || 'Agent',
    message: values.message || 'Hello. Can we talk for a moment?', reason: values.reason,
    context: values.context, goal: values.goal, questions: values.questions ? JSON.parse(values.questions) : [] });
  console.log(JSON.stringify(publicCall(result.call)));
} catch (error) { console.error(error.message); process.exitCode = 1; }
