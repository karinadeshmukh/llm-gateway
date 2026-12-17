import http from 'k6/http';
import { check, sleep } from 'k6';
import { Counter, Rate } from 'k6/metrics';

const cacheHits = new Counter('gateway_cache_hits');
const cacheHitRate = new Rate('gateway_cache_hit_rate');

export const options = {
  stages: [
    { duration: '10s', target: 10 },
    { duration: '30s', target: 25 },
    { duration: '10s', target: 0 },
  ],
  thresholds: {
    http_req_failed: ['rate<0.05'],
    http_req_duration: ['p(95)<500'],
  },
};

const BASE_URL = __ENV.GATEWAY_URL || 'http://localhost:8080';
const API_KEY = __ENV.API_KEY || 'sk-gw-replace-me';

const CACHEABLE_PROMPTS = [
  'What is Spring Cloud Gateway?',
  'How do Redis Lua scripts prevent race conditions?',
  'Explain pgvector HNSW indexing in one sentence.',
];

export default function () {
  // 70% repeated/cacheable prompts, 30% unique prompts
  const useCacheable = Math.random() < 0.7;
  const prompt = useCacheable
    ? CACHEABLE_PROMPTS[Math.floor(Math.random() * CACHEABLE_PROMPTS.length)]
    : `Unique query ${__VU}-${__ITER}-${Date.now()}`;

  const payload = JSON.stringify({
    model: 'mock-gpt-4o',
    temperature: 0.1,
    messages: [{ role: 'user', content: prompt }],
  });

  const res = http.post(`${BASE_URL}/v1/chat/completions`, payload, {
    headers: {
      'Content-Type': 'application/json',
      Authorization: `Bearer ${API_KEY}`,
    },
  });

  check(res, {
    'status is 200 or 429': (r) => r.status === 200 || r.status === 429,
  });

  if (res.status === 200) {
    const isHit = res.headers['X-Cache'] === 'HIT';
    cacheHitRate.add(isHit);
    if (isHit) {
      cacheHits.add(1);
    }
  }

  sleep(0.1);
}
