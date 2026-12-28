import React from 'react';
import {cardRef} from '../data/Catalog';
import type {ItemCard} from '../data/models';
import type {Target} from './focus';
import {isLandscape} from './format';
import {useNavigation} from './navigation';
import {PosterTile} from './PosterTile';

interface Props {
  card: ItemCard;
  autoFocus?: boolean;
  /** By default, videos have a 16:9 thumbnail. */
  landscape?: boolean;
  width?: number;
  onFocus?: () => void;
  /** The year unless told otherwise. */
  subtitle?: string;
  targetRef?: React.RefObject<Target | null>;
}

/** A title of a list, which opens its page. */
export const CardTile = ({
  card,
  autoFocus,
  landscape = isLandscape(card),
  onFocus,
  subtitle,
  targetRef,
  width,
}: Props) => {
  const {catalog, open, watched} = useNavigation();
  const ref = cardRef(card);
  return (
    <PosterTile
      autoFocus={autoFocus}
      image={card.posterUrl ? catalog.mediaUrl(card.posterUrl) : null}
      landscape={landscape}
      onFocus={onFocus}
      onPress={() => open({name: 'detail', item: ref})}
      subtitle={subtitle ?? card.year?.toString()}
      targetRef={targetRef}
      width={width}
      testID={`card-${card.id}`}
      title={card.title}
      unwatched={watched[ref.id] ? null : card.unwatchedCount}
      watched={watched[ref.id] ?? card.watched}
    />
  );
};
