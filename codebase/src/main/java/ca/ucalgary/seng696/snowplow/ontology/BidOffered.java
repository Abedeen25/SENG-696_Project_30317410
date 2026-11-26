package ca.ucalgary.seng696.snowplow.ontology;

import jade.content.Predicate;

/**
 * Content of a Contract Net PROPOSE: {@code (BidOffered (Bid :plowId 2 :costM 0.0 ...))}.
 * Like the other predicates it wraps one concept, because FIPA-SL encodes predicate slots by
 * position.
 */
public class BidOffered implements Predicate {

    private Bid bid;

    public BidOffered() {
    }

    public BidOffered(Bid bid) {
        this.bid = bid;
    }

    public Bid getBid() { return bid; }
    public void setBid(Bid bid) { this.bid = bid; }
}
