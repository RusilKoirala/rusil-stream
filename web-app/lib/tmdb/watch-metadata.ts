import { getTMDBImageUrl, tmdbRequest } from './client';

export interface WatchMetadata {
  title?: string;
  posterPath: string | null;
  backdropPath: string | null;
  year?: string;
  rating?: number;
}

/**
 * Fetch the display metadata cached on watch history rows.
 */
export async function fetchWatchMetadata(
  contentId: number,
  contentType: 'movie' | 'tv'
): Promise<WatchMetadata> {
  const details = await tmdbRequest<{
    title?: string;
    name?: string;
    poster_path: string | null;
    backdrop_path: string | null;
    release_date?: string;
    first_air_date?: string;
    vote_average?: number;
  }>({ endpoint: `/${contentType}/${contentId}` });

  const posterPath = getTMDBImageUrl(details.poster_path, 'w500');

  return {
    title: details.title || details.name,
    posterPath,
    backdropPath: getTMDBImageUrl(details.backdrop_path, 'w780') || posterPath,
    year: (details.release_date || details.first_air_date)?.split('-')[0] || undefined,
    rating: details.vote_average,
  };
}
