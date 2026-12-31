# Task 011-05: Remarks of the reviews of part 1

- **Needs:** 011-04, and the Product Owner's verdict on the sound
- **ADR:** [0024](../../adr/0024-match-lines.md) · **Design:** [011-match-lines](../../design/011-match-lines.md)

None of these blocked its task. Found by the reviewers in #145, #146 and #148.

1. **Marks tapped twice as fast as the found beats** bend the music too much: 131 of 426 results over 8%. The count of 010 gives two marks the same count, and `known` drops one (`beat/src/Marks.cpp`).
2. `togetherForms` (`MatchRow.kt`) counts a track whose beats could not be searched as one that will move. Seen in the code, not reproduced.
3. The fake match of the fixtures does not land on the lines: the pictures `tracks_match_done_*` say "apart" right after the tap. With the real engine the lane says "together".
4. "± 4%" is not in the spoken name of the BPM.
5. A held **−** or **+** on the leader works out every lane at each step, about 4 ms for each long track, on the main thread.
6. "Mark near" is tested with the fake engine only.
7. `TempoMenu.kt`, line 45: 121 columns.
