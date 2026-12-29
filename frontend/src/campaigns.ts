export type StoreCampaign = { id: string; name: string; image: string; description: string; query: string; art: 'court' | 'metro' | 'daily' | 'dark' }

export const storeCampaigns: StoreCampaign[] = [
  { id: 'court-high', name: 'Court High', image: '/products/court-high-1200.webp', description: 'High-top court style', query: 'Court Originals', art: 'court' },
  { id: 'metro-runner', name: 'Metro Runner', image: '/products/metro-runner-1200.webp', description: 'Running shoes for city routes', query: 'Metro Motion', art: 'metro' },
  { id: 'daily-canvas', name: 'Daily Canvas', image: '/products/daily-canvas-1200.webp', description: 'Canvas shoes for everyday wear', query: 'Daily Essentials', art: 'daily' },
  { id: 'after-dark', name: 'After Dark', image: '/products/after-dark-1200.webp', description: 'Dark tones for going out', query: 'After Hours', art: 'dark' },
]

export function campaignDestination(campaign: StoreCampaign) {
  return { path: '/', query: { q: campaign.query, view: 'all' }, hash: '#catalog-heading' }
}
