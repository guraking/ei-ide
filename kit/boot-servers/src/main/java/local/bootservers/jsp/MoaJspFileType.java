package local.bootservers.jsp;

import com.intellij.icons.AllIcons;
import com.intellij.openapi.fileTypes.LanguageFileType;
import local.bootservers.BootServersBundle;
import org.jetbrains.annotations.NotNull;

import javax.swing.Icon;

/** .jsp · .jspf · .tag · .tagf 파일 종류(확장자는 META-INF/moa-jsp.xml 에서 잇는다). */
public final class MoaJspFileType extends LanguageFileType {

    public static final MoaJspFileType INSTANCE = new MoaJspFileType();
    private static final String DEFAULT_EXTENSION = "jsp";

    private MoaJspFileType() {
        super(MoaJspLanguage.INSTANCE);
    }

    @Override
    public @NotNull String getName() {
        return "Moa JSP";
    }

    @Override
    public @NotNull String getDescription() {
        return BootServersBundle.message("jsp.filetype.description");
    }

    @Override
    public @NotNull String getDefaultExtension() {
        return DEFAULT_EXTENSION;
    }

    @Override
    public Icon getIcon() {
        return AllIcons.FileTypes.Jsp;
    }
}
