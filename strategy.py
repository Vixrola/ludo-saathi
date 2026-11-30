"""LudoSaathi's offline score-based move selector.

Pass in legal moves from the board reader. For each move, list the opponent's
distinct die results that would let them capture the moved piece on their next
roll. The selector assumes a fair six-sided die and one opponent reply.
"""

from dataclasses import dataclass
from fractions import Fraction


HOME_BONUS = 56


@dataclass(frozen=True)
class Move:
    piece: str
    step_points: int
    piece_points: int
    captured_points: int = 0
    reaches_home: bool = False
    threatening_rolls: frozenset[int] = frozenset()

    @property
    def score_swing(self) -> int:
        bonus = HOME_BONUS if self.reaches_home else 0
        return self.step_points + bonus + self.captured_points

    @property
    def points_at_risk(self) -> int:
        if self.reaches_home or not self.threatening_rolls:
            return 0
        return self.piece_points + self.step_points


def choose_move(
    moves: list[Move],
    *,
    own_score: int,
    opponent_score: int,
    own_turn: bool,
    match_finished: bool = False,
    opponent_has_reply: bool = True,
) -> Move | None:
    """Choose among legal moves or wait when the player cannot act.

    Set opponent_has_reply=False only when the game confirms no reply remains.
    The match clock reaching zero does not itself confirm either match state.
    """
    if match_finished or not own_turn or not moves:
        return None

    def rank(move: Move) -> tuple[Fraction, int, int]:
        margin = own_score - opponent_score + move.score_swing
        exposure = move.points_at_risk if opponent_has_reply else 0
        expected_loss = Fraction(exposure * len(move.threatening_rolls), 6)
        return margin - expected_loss, margin - exposure, move.score_swing

    return max(moves, key=rank)


if __name__ == "__main__":
    exposed = Move("yellow-1", step_points=4, piece_points=50,
                   threatening_rolls=frozenset({2, 3, 5}))
    safe = Move("yellow-2", step_points=4, piece_points=12)
    home = Move("yellow-3", step_points=4, piece_points=52, reaches_home=True)
    capture = Move("yellow-4", step_points=2, piece_points=18, captured_points=28)
    for label, moves in [
        ("Protect a 50-point piece", [exposed, safe]),
        ("Take the home bonus", [safe, home]),
        ("Capture a 28-point opponent", [safe, capture]),
    ]:
        choice = choose_move(moves, own_score=67, opponent_score=69, own_turn=True)
        print(f"{label}: {choice.piece}, immediate score swing +{choice.score_swing}")
