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
  targetRef?: React.RefObject<Target | null>;
}

/** A title of a list, which opens its page. */
export const CardTile = ({card, autoFocus, targetRef}: Props) => {
  const {catalog, open, watched} = useNavigation();
  const ref = cardRef(card);
  return (
    <PosterTile
      autoFocus={autoFocus}
      image={card.posterUrl ? catalog.mediaUrl(card.posterUrl) : null}
      landscape={isLandscape(card)}
      onPress={() => open({name: 'detail', item: ref})}
      subtitle={card.year?.toString()}
      targetRef={targetRef}
      testID={`card-${card.id}`}
      title={card.title}
      unwatched={watched[ref.id] ? null : card.unwatchedCount}
      watched={watched[ref.id] ?? card.watched}
    />
  );
};
