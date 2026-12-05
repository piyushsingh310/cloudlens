// This mock data is strictly for the Phase 4 UI implementation.
// It will be replaced by real API calls in a future phase.

export const mockPartners = [
  { id: 'p1', name: 'Zomato Food Deliveries', type: 'Food Delivery' },
  { id: 'p2', name: 'Airbnb Rentals', type: 'Property Platform' },
  { id: 'p3', name: 'Reddit Avatars', type: 'Social Community' }
];

export const mockGalleries = [
  { id: 'g1', partnerId: 'p1', name: 'Spring Campaigns', isPublic: true, itemCount: 12 },
  { id: 'g2', partnerId: 'p1', name: 'Internal Assets', isPublic: false, itemCount: 45 },
  { id: 'g3', partnerId: 'p2', name: 'Luxury Villas', isPublic: true, itemCount: 8 }
];

export const mockMedia = [
  {
    id: 'm1',
    galleryId: 'g1',
    partnerId: 'p1',
    originalName: 'burger_high_res_v2.png',
    url: 'https://images.unsplash.com/photo-1568901346375-23c9450c58cd?auto=format&fit=crop&w=800&q=80',
    status: 'COMPLETED',
    safetyState: 'SAFE',
    originalSize: '5.2 MB',
    optimizedSize: '1.1 MB'
  },
  {
    id: 'm2',
    galleryId: 'g1',
    partnerId: 'p1',
    originalName: 'pizza_campaign_final.jpg',
    url: 'https://images.unsplash.com/photo-1513104890138-7c749659a591?auto=format&fit=crop&w=800&q=80',
    status: 'COMPLETED',
    safetyState: 'SAFE',
    originalSize: '4.8 MB',
    optimizedSize: '950 KB'
  },
  {
    id: 'm3',
    galleryId: 'g1',
    partnerId: 'p1',
    originalName: 'inappropriate_user_upload.jpg',
    url: 'https://images.unsplash.com/photo-1582213782179-e0d53f98f2ca?auto=format&fit=crop&w=800&q=80',
    status: 'COMPLETED',
    safetyState: 'FLAGGED',
    originalSize: '3.4 MB',
    optimizedSize: '1.2 MB'
  },
  {
    id: 'm4',
    galleryId: 'g3',
    partnerId: 'p2',
    originalName: 'villa_exterior_raw.cr2',
    url: 'https://images.unsplash.com/photo-1600596542815-ffad4c1539a9?auto=format&fit=crop&w=800&q=80',
    status: 'COMPLETED',
    safetyState: 'SAFE',
    originalSize: '24.5 MB',
    optimizedSize: '2.3 MB'
  },
  {
    id: 'm5',
    galleryId: 'g3',
    partnerId: 'p2',
    originalName: 'living_room_staging.png',
    url: 'https://images.unsplash.com/photo-1600210492486-724fe5c67fb0?auto=format&fit=crop&w=800&q=80',
    status: 'PROCESSING',
    safetyState: 'SAFE',
    originalSize: '6.7 MB',
    optimizedSize: null
  },
  {
    id: 'm6',
    galleryId: null,
    partnerId: 'p1',
    originalName: 'menu_scanned_upload.jpg',
    url: 'https://images.unsplash.com/photo-1555396273-367ea4eb4db5?auto=format&fit=crop&w=800&q=80',
    status: 'PENDING',
    safetyState: 'REVIEW',
    originalSize: '2.1 MB',
    optimizedSize: null
  }
];

export const mockPartnerStats = {
  totalMedia: 342,
  processedImages: 310,
  flaggedImages: 4,
  storageSavings: "14.2 GB"
};
