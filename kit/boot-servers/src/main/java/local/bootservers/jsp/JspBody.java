package local.bootservers.jsp;

import com.intellij.lang.ASTNode;
import com.intellij.psi.PsiElement;
import org.jetbrains.annotations.Nullable;

/** 여는 표시와 닫는 표시 사이에 글 한 덩이를 품은 마디(EL · 스크립팅). */
interface JspBody extends PsiElement {

    /** 안 글 조각. 비어 있으면 null. */
    @Nullable ASTNode bodyNode();
}
