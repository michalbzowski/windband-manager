-- #356: nazwa próby (opcjonalna); istniejące wiersze pozostają bez nazwy
ALTER TABLE rehearsals ADD COLUMN title VARCHAR(255);
