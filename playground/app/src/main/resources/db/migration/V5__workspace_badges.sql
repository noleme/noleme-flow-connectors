-- One or two letters, or the name of a pictogram of the page. Without any, the page takes the letters of the name
ALTER TABLE workspaces ADD COLUMN badge TEXT NOT NULL DEFAULT '';
