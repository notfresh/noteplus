package person.notfresh.noteplus.util;

/**
 * 花费输入行的「临时展开 / 收起」状态机。
 *
 * <p><b>为什么抽出来</b>:这个开关牵涉好几处 —— 布局默认值、按钮文案、搜索模式
 * 进出的恢复、保存后的收起、"花费必填"被拦住时的展开。逻辑散在 Activity 里
 * 既不好读也不好验,抽成一个小对象后,状态迁移可以直接跑单测。
 *
 * <p><b>两层开关的分工</b>:
 * <ul>
 *   <li>项目设置里的「在记录里显示花费金额」:决定这个项目<b>用不用</b>花费
 *       (列表里显不显示 [¥xx]、评论弹窗里给不给花费输入框)</li>
 *   <li>本状态机:决定<b>这一次</b>要不要输入花费(输入行临时展开)</li>
 * </ul>
 *
 * <p><b>为什么临时</b>:花费输入行挺占地方的,而大多数记录没有花费。
 * 平时收起,真有花钱的账时点一下拉出来,记完保存又自动收回去。
 *
 * <p>不落盘 —— 这是"这一次记"的临时状态,不是用户偏好。
 */
public final class CostRowToggle {

    /** 收起时按钮的文案。 */
    public static final String LABEL_COLLAPSED = "¥ 花费";
    /** 展开时按钮的文案。 */
    public static final String LABEL_EXPANDED = "收起花费";

    /** 当前是否展开。 */
    private boolean expanded;

    public boolean isExpanded() {
        return expanded;
    }

    /**
     * 点按钮切换展开/收起。
     *
     * @return 切换后的状态(展开 = true)
     */
    public boolean toggle() {
        expanded = !expanded;
        return expanded;
    }

    /**
     * 展开(「花费必填」把保存拦住时调用 —— 得先让用户看见要填哪)。
     */
    public void expand() {
        expanded = true;
    }

    /**
     * 收起(保存后调用 —— 这次记完了,下一次从头来)。
     */
    public void collapse() {
        expanded = false;
    }

    /**
     * 按钮文案跟着状态走。
     */
    public String buttonLabel() {
        return expanded ? LABEL_EXPANDED : LABEL_COLLAPSED;
    }
}
