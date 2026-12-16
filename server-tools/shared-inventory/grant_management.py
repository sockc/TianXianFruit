"""Read-only management view. No foreign-to-foreign sharing relationships."""
from grant_lifecycle import uid

def management_view(viewer_book, viewer_owner, owners, shares):
    viewer, actor = uid(viewer_book), uid(viewer_owner)
    if owners.get(viewer) != actor:
        raise ValueError("BOOK_SCOPE")
    peers = sorted(b for b,u in owners.items() if b != viewer and u != actor)
    result, seen = [], set()
    for s in shares:
        if s.source_book == viewer and s.source_owner == actor:
            direction, peer, peer_owner = "OUTGOING", s.recipient_book, s.recipient_owner
        elif s.recipient_book == viewer and s.recipient_owner == actor:
            direction, peer, peer_owner = "INCOMING", s.source_book, s.source_owner
        else:
            raise ValueError("GRANT_SCOPE")
        if peer not in peers or owners.get(peer) != peer_owner:
            continue
        key = (direction,peer)
        if key in seen:
            raise ValueError("DUPLICATE_GRANT")
        seen.add(key)
        actions = []
        if s.state == "PENDING":
            actions = ["revoke"] if direction == "OUTGOING" else ["accept","reject","revoke"]
        elif s.state == "ACTIVE":
            actions = ["revoke"]
        elif direction == "OUTGOING" and s.state in ("REJECTED","REVOKED"):
            actions = ["invite"]
        result.append(dict(peer_book_id=peer,direction=direction,state=s.state,
                           revision=s.revision,accepted_day=s.accepted_day,actions=actions))
    for peer in peers:
        if ("OUTGOING",peer) not in seen:
            result.append(dict(peer_book_id=peer,direction="OUTGOING",state="NONE",
                               revision=0,accepted_day=None,actions=["invite"]))
    return dict(book_id=viewer,peers=peers,grants=sorted(result,key=lambda g:(g["peer_book_id"],g["direction"])))
